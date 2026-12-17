package com.shoploc.order.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.shoploc.order.client.CatalogArticle;
import com.shoploc.order.client.CatalogStore;
import com.shoploc.order.client.StockLine;
import com.shoploc.order.client.StoreServiceClient;
import com.shoploc.order.config.ShoplocProperties;
import com.shoploc.order.dto.CheckoutResponse;
import com.shoploc.order.dto.CreateOrderRequest;
import com.shoploc.order.entity.CartItem;
import com.shoploc.order.entity.Checkout;
import com.shoploc.order.entity.CustomerOrder;
import com.shoploc.order.entity.OrderLine;
import com.shoploc.order.entity.OrderStatus;
import com.shoploc.order.entity.OrderStatusHistory;
import com.shoploc.order.entity.PaymentMode;
import com.shoploc.order.entity.PaymentStatus;
import com.shoploc.order.exception.EmptyCartException;
import com.shoploc.order.exception.InvalidPickupSlotException;
import com.shoploc.order.exception.PaymentModeNotAllowedException;
import com.shoploc.order.exception.StoreNotFoundException;
import com.shoploc.order.exception.UnavailableArticlesException;
import org.springframework.stereotype.Service;

/**
 * Turns the cart of the customer into one order per store (UC-CLI-09).
 * <ol>
 *   <li>check the payment mode, the cart and the pickup slots (no remote call yet);</li>
 *   <li>read the stores and the current prices from store-service, and compute the totals;</li>
 *   <li>reserve the stock of each order (the order ids are generated before, so a repeated call is safe);</li>
 *   <li>save the orders and empty the cart in one transaction, only if the cart was not changed meanwhile.</li>
 * </ol>
 * If a reservation or the save fails, the stock already reserved for the orders is released.
 * <p>
 * This method is NOT transactional: no database connection is held while waiting for store-service.
 * The transaction is in {@link OrderPersistenceService}.
 */
@Service
public class OrderService {

    /** Role written in the history for an action made by the customer (same names as the token roles). */
    static final String CUSTOMER_ROLE = "CUSTOMER";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int PICKUP_CODE_BOUND = 1_000_000;

    private final CartPersistenceService carts;
    private final OrderPersistenceService orders;
    private final StoreServiceClient storeService;
    private final Clock clock;
    private final ShoplocProperties properties;

    public OrderService(CartPersistenceService carts, OrderPersistenceService orders,
                        StoreServiceClient storeService, Clock clock, ShoplocProperties properties) {
        this.carts = carts;
        this.orders = orders;
        this.storeService = storeService;
        this.clock = clock;
        this.properties = properties;
    }

    /** An order being created, with the products whose stock must be reserved. */
    private record PlannedOrder(CustomerOrder order, List<StockLine> products) {
    }

    /**
     * @param customerId  the subject of the token, never an id sent in the request
     * @param displayName the name stored on the order, so the merchant can call the customer
     */
    public CheckoutResponse createOrder(UUID customerId, String displayName, CreateOrderRequest request) {
        Instant now = clock.instant();
        checkPaymentModeAllowed(request.paymentMode());
        CartContent cart = carts.read(customerId);
        if (cart.isEmpty()) {
            throw new EmptyCartException();
        }
        Map<UUID, CreateOrderRequest.Slot> slotByStore = slotsPerStore(cart.storeIds(), request.slots(), now);

        List<PlannedOrder> planned = planOrders(customerId, displayName, request.paymentMode(), cart, slotByStore,
                now);
        Checkout checkout = newCheckout(customerId, planned, now);

        reserveThenSave(checkout, planned, cart);
        return CheckoutResponse.from(checkout);
    }

    /** Only payment at the store is open for now; ONLINE needs the payment feature flag; WALLET is not available. */
    private void checkPaymentModeAllowed(PaymentMode paymentMode) {
        boolean allowed = paymentMode == PaymentMode.ON_SITE
                || (paymentMode == PaymentMode.ONLINE && properties.payments().onlineEnabled());
        if (!allowed) {
            throw new PaymentModeNotAllowedException(paymentMode);
        }
    }

    /** One slot for each store of the cart, and only for them; each slot respects the minimal lead time. */
    private Map<UUID, CreateOrderRequest.Slot> slotsPerStore(Set<UUID> cartStoreIds,
                                                            List<CreateOrderRequest.Slot> requestedSlots,
                                                            Instant now) {
        Duration minLeadTime = Duration.ofMinutes(properties.orders().minLeadMinutes());
        Instant earliestStart = now.plus(minLeadTime);
        Map<UUID, CreateOrderRequest.Slot> slotByStore = new HashMap<>();
        for (CreateOrderRequest.Slot slot : requestedSlots) {
            if (!cartStoreIds.contains(slot.storeId())) {
                throw new InvalidPickupSlotException(
                        "A pickup slot was given for a store that is not in the cart: " + slot.storeId());
            }
            if (!slot.pickupSlotStart().isBefore(slot.pickupSlotEnd())) {
                throw new InvalidPickupSlotException("The pickup slot must start before it ends");
            }
            if (slot.pickupSlotStart().isBefore(earliestStart)) {
                throw new InvalidPickupSlotException("The pickup slot must start at least "
                        + minLeadTime.toMinutes() + " minutes from now");
            }
            if (slotByStore.put(slot.storeId(), slot) != null) {
                throw new InvalidPickupSlotException("Several pickup slots were given for store " + slot.storeId());
            }
        }
        for (UUID storeId : cartStoreIds) {
            if (!slotByStore.containsKey(storeId)) {
                throw new InvalidPickupSlotException("A pickup slot is missing for store " + storeId);
            }
        }
        return slotByStore;
    }

    /**
     * Reads every store and its prices, then builds the orders with the catalogue prices (never the client's).
     * All unpublished articles of all stores are collected before failing, so the customer can fix the whole
     * cart at once.
     */
    private List<PlannedOrder> planOrders(UUID customerId, String displayName, PaymentMode paymentMode,
                                          CartContent cart, Map<UUID, CreateOrderRequest.Slot> slotByStore,
                                          Instant now) {
        List<PlannedOrder> planned = new ArrayList<>();
        List<UUID> unavailableArticleIds = new ArrayList<>();

        for (UUID storeId : cart.storeIds()) {
            CatalogStore store = storeService.findActiveStore(storeId)
                    .orElseThrow(() -> new StoreNotFoundException(storeId));
            Map<UUID, CatalogArticle> publishedArticles = storeService.findPublishedArticles(storeId).stream()
                    .collect(Collectors.toMap(CatalogArticle::id, Function.identity()));

            // The id is generated now, before the reservation, so store-service can recognise a repeated call
            CustomerOrder order = new CustomerOrder(UUID.randomUUID(), customerId, displayName, store.id(),
                    store.name(), now);
            List<StockLine> products = new ArrayList<>();
            for (CartItem item : cart.itemsOf(storeId)) {
                CatalogArticle article = publishedArticles.get(item.getArticleId());
                if (article == null) {
                    unavailableArticleIds.add(item.getArticleId());
                } else {
                    order.addLine(new OrderLine(article.id(), article.name(), article.priceCents(),
                            item.getQuantity()));
                    if (article.stockManaged()) {
                        products.add(new StockLine(article.id(), item.getQuantity()));
                    }
                }
            }
            CreateOrderRequest.Slot slot = slotByStore.get(storeId);
            confirm(order, slot, paymentMode, customerId, now);
            planned.add(new PlannedOrder(order, products));
        }

        if (!unavailableArticleIds.isEmpty()) {
            throw new UnavailableArticlesException(unavailableArticleIds);
        }
        return planned;
    }

    /** A new order is CONFIRMED and TO_PAY (paid at the store), with a pickup code and a "creation" history line. */
    private static void confirm(CustomerOrder order, CreateOrderRequest.Slot slot, PaymentMode paymentMode,
                                UUID customerId, Instant now) {
        order.setPickupSlot(slot.pickupSlotStart(), slot.pickupSlotEnd());
        order.setPaymentMode(paymentMode);
        order.setStatus(OrderStatus.CONFIRMED);
        order.setPaymentStatus(PaymentStatus.TO_PAY);
        order.setPickupCode(newPickupCode());
        order.setTotalAmount(order.getLines().stream().mapToLong(OrderLine::getLineTotal).reduce(0L, Math::addExact));
        order.addHistory(new OrderStatusHistory(OrderStatus.CONFIRMED, customerId, CUSTOMER_ROLE, now));
    }

    /** Six digits that the customer shows at the store, for example "042917". */
    private static String newPickupCode() {
        return String.format("%06d", RANDOM.nextInt(PICKUP_CODE_BOUND));
    }

    private static Checkout newCheckout(UUID customerId, List<PlannedOrder> planned, Instant now) {
        Checkout checkout = new Checkout(customerId, now);
        planned.forEach(plannedOrder -> checkout.addOrder(plannedOrder.order()));
        checkout.setTotalAmount(checkout.getOrders().stream()
                .mapToLong(CustomerOrder::getTotalAmount).reduce(0L, Math::addExact));
        checkout.setRequestHash(fingerprint(checkout));
        return checkout;
    }

    /**
     * Reserves the stock of each order, then saves. If anything fails, the orders already sent for reservation
     * are released, and the first error is given to the customer.
     */
    private void reserveThenSave(Checkout checkout, List<PlannedOrder> planned, CartContent cart) {
        List<UUID> reservedOrderIds = new ArrayList<>();
        try {
            for (PlannedOrder plannedOrder : planned) {
                // Added before the call: after a timeout we cannot know if the stock was reserved,
                // and releasing an order that has no reservation is not an error (404 ignored).
                reservedOrderIds.add(plannedOrder.order().getId());
                storeService.reserveStock(plannedOrder.order().getId(), plannedOrder.products());
            }
            orders.saveOrdersAndClearCart(checkout, cart);
        } catch (RuntimeException e) {
            releaseQuietly(reservedOrderIds, e);
            throw e;
        }
    }

    /**
     * No order was saved, so the stock reserved for them goes back on sale. A release that fails is kept
     * as a suppressed exception: the customer still gets the first error, which explains the real problem.
     * A durable retry of the failed releases comes with GLOP-99.
     */
    private void releaseQuietly(List<UUID> orderIds, RuntimeException failure) {
        for (UUID orderId : orderIds) {
            try {
                storeService.releaseStock(orderId);
            } catch (RuntimeException releaseError) {
                failure.addSuppressed(releaseError);
            }
        }
    }

    /**
     * SHA-256 of what was ordered (stores, slots, payment mode, articles, quantities). Stored in
     * order_checkout.request_hash so that the idempotency ticket (GLOP-108) can tell a replayed request from a
     * different one.
     */
    static String fingerprint(Checkout checkout) {
        StringBuilder content = new StringBuilder(checkout.getCustomerId().toString());
        for (CustomerOrder order : checkout.getOrders()) {
            content.append('|').append(order.getStoreId())
                    .append('|').append(order.getPickupSlotStart())
                    .append('|').append(order.getPickupSlotEnd())
                    .append('|').append(order.getPaymentMode());
            for (OrderLine line : order.getLines()) {
                content.append('|').append(line.getArticleId()).append('x').append(line.getQuantity());
            }
        }
        return sha256(content.toString());
    }

    private static String sha256(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            // Every Java runtime must provide SHA-256, so this cannot happen.
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
