package com.shoploc.order.application.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.shoploc.order.application.port.in.CreateOrderCommand;
import com.shoploc.order.application.port.in.CreateOrderCommand.RequestedSlot;
import com.shoploc.order.application.port.in.CreateOrderUseCase;
import com.shoploc.order.application.port.out.CartPort;
import com.shoploc.order.application.port.out.CatalogPort;
import com.shoploc.order.application.port.out.OrderRepository;
import com.shoploc.order.application.port.out.StockReservationPort;
import com.shoploc.order.application.port.out.TransactionPort;
import com.shoploc.order.domain.Article;
import com.shoploc.order.domain.Cart;
import com.shoploc.order.domain.CartItem;
import com.shoploc.order.domain.Checkout;
import com.shoploc.order.domain.Order;
import com.shoploc.order.domain.OrderLine;
import com.shoploc.order.domain.PaymentMode;
import com.shoploc.order.domain.PickupSlot;
import com.shoploc.order.domain.Store;
import com.shoploc.order.domain.exception.EmptyCartException;
import com.shoploc.order.domain.exception.InvalidPickupSlotException;
import com.shoploc.order.domain.exception.PaymentModeNotAllowedException;
import com.shoploc.order.domain.exception.StoreNotFoundException;
import com.shoploc.order.domain.exception.UnavailableArticlesException;

/**
 * Creates one order per store of the cart.
 * <ol>
 *   <li>check the payment mode, the cart and the pickup slots (no remote call yet);</li>
 *   <li>read the stores and the current prices from the store-service;</li>
 *   <li>reserve the stock (the order ids are generated before, so the call can be repeated safely);</li>
 *   <li>save the orders and empty the cart in one transaction, only if the cart was not changed meanwhile.</li>
 * </ol>
 * If a reservation or the save fails, the stock already reserved for the orders is released.
 * The reservation is done outside the database transaction, so no database connection is held
 * while waiting for the store-service.
 * <p>
 * This class has no Spring annotation: it is declared as a bean in the infrastructure (UseCaseConfig).
 */
public class CreateOrderService implements CreateOrderUseCase {

    private final CartPort carts;
    private final CatalogPort catalog;
    private final StockReservationPort stockReservation;
    private final OrderRepository orders;
    private final TransactionPort transaction;
    private final Clock clock;
    private final OrderSettings settings;

    public CreateOrderService(CartPort carts, CatalogPort catalog, StockReservationPort stockReservation,
                              OrderRepository orders, TransactionPort transaction, Clock clock,
                              OrderSettings settings) {
        this.carts = carts;
        this.catalog = catalog;
        this.stockReservation = stockReservation;
        this.orders = orders;
        this.transaction = transaction;
        this.clock = clock;
        this.settings = settings;
    }

    @Override
    public Checkout createOrder(CreateOrderCommand command) {
        Instant now = clock.instant();
        checkPaymentModeAllowed(command.paymentMode());
        Cart cart = carts.findByCustomerId(command.customer().id())
                .filter(found -> !found.isEmpty())
                .orElseThrow(EmptyCartException::new);
        Map<UUID, PickupSlot> slotByStore = slotsPerStore(cart.storeIds(), command.slots(), now);

        Checkout checkout = buildCheckout(command, cart, slotByStore, now);

        List<Order> reserved = new ArrayList<>();
        try {
            for (Order order : checkout.orders()) {
                // Added before the call: after a timeout we cannot know if the stock was reserved,
                // and releasing an order that has no reservation is harmless.
                reserved.add(order);
                stockReservation.reserve(order);
            }
            // The cart is emptied only if it is still the version that was ordered: an article added meanwhile
            // makes the clear fail (CartModifiedException), which cancels the order save too.
            transaction.inTransaction(() -> {
                orders.save(checkout);
                carts.clear(cart);
            });
        } catch (RuntimeException e) {
            releaseQuietly(reserved, e);
            throw e;
        }
        return checkout;
    }

    /**
     * No order was saved, so the stock reserved for them goes back on sale. A release that fails is kept
     * as a suppressed exception: the customer still gets the first error, which explains the real problem.
     */
    private void releaseQuietly(List<Order> reserved, RuntimeException failure) {
        for (Order order : reserved) {
            try {
                stockReservation.release(order.id());
            } catch (RuntimeException releaseError) {
                failure.addSuppressed(releaseError);
            }
        }
    }

    /** Only payment at the store is open for now; ONLINE needs the payment feature flag; WALLET is not available. */
    private void checkPaymentModeAllowed(PaymentMode paymentMode) {
        boolean allowed = paymentMode == PaymentMode.ON_SITE
                || (paymentMode == PaymentMode.ONLINE && settings.onlinePaymentEnabled());
        if (!allowed) {
            throw new PaymentModeNotAllowedException(paymentMode);
        }
    }

    /** One slot for each store of the cart, and only for them; each slot respects the minimal lead time. */
    private Map<UUID, PickupSlot> slotsPerStore(Set<UUID> cartStoreIds, List<RequestedSlot> requestedSlots,
                                                Instant now) {
        Instant earliestStart = now.plus(settings.minLeadTime());
        Map<UUID, PickupSlot> slotByStore = new HashMap<>();
        for (RequestedSlot requested : requestedSlots) {
            if (!cartStoreIds.contains(requested.storeId())) {
                throw new InvalidPickupSlotException(
                        "A pickup slot was given for a store that is not in the cart: " + requested.storeId());
            }
            PickupSlot slot = new PickupSlot(requested.start(), requested.end());
            if (!slot.startsNotBefore(earliestStart)) {
                throw new InvalidPickupSlotException("The pickup slot must start at least "
                        + settings.minLeadTime().toMinutes() + " minutes from now");
            }
            if (slotByStore.put(requested.storeId(), slot) != null) {
                throw new InvalidPickupSlotException("Several pickup slots were given for store " + requested.storeId());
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
     * Reads every store and its prices, then builds the orders. All unpublished articles of all stores
     * are collected before failing, so the customer can fix the whole cart at once.
     */
    private Checkout buildCheckout(CreateOrderCommand command, Cart cart, Map<UUID, PickupSlot> slotByStore,
                                   Instant now) {
        UUID checkoutId = UUID.randomUUID();
        List<Order> newOrders = new ArrayList<>();
        List<UUID> unavailableArticleIds = new ArrayList<>();

        for (UUID storeId : cart.storeIds()) {
            Store store = catalog.findActiveStore(storeId).orElseThrow(() -> new StoreNotFoundException(storeId));
            Map<UUID, Article> publishedArticles = catalog.findPublishedArticles(storeId).stream()
                    .collect(Collectors.toMap(Article::id, Function.identity()));

            List<OrderLine> lines = new ArrayList<>();
            for (CartItem item : cart.itemsOf(storeId)) {
                Article article = publishedArticles.get(item.articleId());
                if (article == null) {
                    unavailableArticleIds.add(item.articleId());
                } else {
                    lines.add(OrderLine.of(article, item.quantity()));
                }
            }
            if (unavailableArticleIds.isEmpty()) {
                newOrders.add(Order.create(checkoutId, command.customer(), store, slotByStore.get(storeId),
                        lines, command.paymentMode(), now));
            }
        }

        if (!unavailableArticleIds.isEmpty()) {
            throw new UnavailableArticlesException(unavailableArticleIds);
        }
        return new Checkout(checkoutId, command.customer().id(), newOrders, now);
    }
}
