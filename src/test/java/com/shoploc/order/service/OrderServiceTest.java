package com.shoploc.order.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.shoploc.order.client.CatalogArticle;
import com.shoploc.order.client.CatalogStore;
import com.shoploc.order.client.StockLine;
import com.shoploc.order.client.StoreServiceClient;
import com.shoploc.order.config.ShoplocProperties;
import com.shoploc.order.dto.CheckoutResponse;
import com.shoploc.order.dto.CheckoutResponse.OrderResponse;
import com.shoploc.order.dto.CreateOrderRequest;
import com.shoploc.order.dto.CreateOrderRequest.Slot;
import com.shoploc.order.entity.CartItem;
import com.shoploc.order.entity.Checkout;
import com.shoploc.order.entity.CustomerOrder;
import com.shoploc.order.entity.OrderLine;
import com.shoploc.order.entity.OrderStatus;
import com.shoploc.order.entity.OrderStatusHistory;
import com.shoploc.order.entity.PaymentMode;
import com.shoploc.order.entity.PaymentStatus;
import com.shoploc.order.exception.CartModifiedException;
import com.shoploc.order.exception.EmptyCartException;
import com.shoploc.order.exception.InsufficientStockException;
import com.shoploc.order.exception.InvalidPickupSlotException;
import com.shoploc.order.exception.PaymentModeNotAllowedException;
import com.shoploc.order.exception.StoreNotFoundException;
import com.shoploc.order.exception.StoreServiceUnavailableException;
import com.shoploc.order.exception.UnavailableArticlesException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.transaction.annotation.Transactional;

class OrderServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T08:00:00Z");
    private static final int MIN_LEAD_MINUTES = 30;
    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final String DISPLAY_NAME = "Client";

    private static final CatalogStore BAKERY = new CatalogStore(UUID.randomUUID(), "Bakery");
    private static final CatalogStore BUTCHER = new CatalogStore(UUID.randomUUID(), "Butcher");
    private static final CatalogArticle BREAD = new CatalogArticle(UUID.randomUUID(), "Bread", 250, true, true);
    private static final CatalogArticle WRAPPING =
            new CatalogArticle(UUID.randomUUID(), "Gift wrapping", 100, false, true);
    private static final CatalogArticle STEAK = new CatalogArticle(UUID.randomUUID(), "Steak", 1200, true, true);

    private final CartPersistenceService carts = mock(CartPersistenceService.class);
    private final OrderPersistenceService orders = mock(OrderPersistenceService.class);
    private final StoreServiceClient storeService = mock(StoreServiceClient.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private OrderService service = newService(false);

    private OrderService newService(boolean onlinePaymentEnabled) {
        ShoplocProperties properties = new ShoplocProperties("lille",
                new ShoplocProperties.Jwt("test-secret-for-unit-tests-only-0123456789"),
                new ShoplocProperties.Orders(MIN_LEAD_MINUTES),
                new ShoplocProperties.Payments(onlinePaymentEnabled),
                new ShoplocProperties.StoreService("http://store-service.test", Duration.ofSeconds(2),
                        "test-internal-key-for-unit-tests-0123456789"));
        return new OrderService(carts, orders, storeService, clock, properties);
    }

    @BeforeEach
    void catalogueKnowsBothStores() {
        when(storeService.findActiveStore(BAKERY.id())).thenReturn(Optional.of(BAKERY));
        when(storeService.findActiveStore(BUTCHER.id())).thenReturn(Optional.of(BUTCHER));
        when(storeService.findPublishedArticles(BAKERY.id())).thenReturn(List.of(BREAD, WRAPPING));
        when(storeService.findPublishedArticles(BUTCHER.id())).thenReturn(List.of(STEAK));
    }

    /** The cart that was read; the same read (same version) must be used to empty it. */
    private CartContent cart;

    private void cartContains(CartItem... items) {
        cart = new CartContent(CUSTOMER_ID, 3, List.of(items));
        when(carts.read(CUSTOMER_ID)).thenReturn(cart);
    }

    private static CartItem item(CatalogStore store, CatalogArticle article, int quantity) {
        return new CartItem(store.id(), article.id(), quantity);
    }

    /** A valid slot: one hour from now, for 30 minutes. */
    private static Slot slotFor(CatalogStore store) {
        return new Slot(store.id(), NOW.plus(Duration.ofHours(1)), NOW.plus(Duration.ofMinutes(90)));
    }

    private static CreateOrderRequest request(PaymentMode paymentMode, Slot... slots) {
        return new CreateOrderRequest(List.of(slots), paymentMode);
    }

    private static CreateOrderRequest onSite(Slot... slots) {
        return request(PaymentMode.ON_SITE, slots);
    }

    private CheckoutResponse create(CreateOrderRequest request) {
        return service.createOrder(CUSTOMER_ID, DISPLAY_NAME, request);
    }

    /** The checkout entity given to the persistence: what would be written in the database. */
    private Checkout savedCheckout() {
        ArgumentCaptor<Checkout> checkout = ArgumentCaptor.forClass(Checkout.class);
        verify(orders).saveOrdersAndClearCart(checkout.capture(), eq(cart));
        return checkout.getValue();
    }

    private void assertNothingSaved() {
        verify(orders, never()).saveOrdersAndClearCart(any(), any());
    }

    @Test
    void theServiceHoldsNoTransactionWhileCallingStoreService() {
        assertThat(OrderService.class.isAnnotationPresent(Transactional.class)).isFalse();
        assertThat(Arrays.stream(OrderService.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(Transactional.class))
                .map(Method::getName))
                .isEmpty();
    }

    @Nested
    class WhenEverythingIsValid {

        @Test
        void createsOneOrderPerStoreLinkedToTheSameCheckout() {
            cartContains(item(BAKERY, BREAD, 2), item(BUTCHER, STEAK, 1), item(BAKERY, WRAPPING, 1));

            CheckoutResponse response = create(onSite(slotFor(BAKERY), slotFor(BUTCHER)));

            Checkout checkout = savedCheckout();
            assertThat(checkout.getOrders()).hasSize(2).allMatch(order -> order.getCheckout() == checkout);
            assertThat(checkout.getOrders()).extracting(CustomerOrder::getStoreId, CustomerOrder::getStoreName)
                    .containsExactly(tuple(BAKERY.id(), "Bakery"), tuple(BUTCHER.id(), "Butcher"));
            assertThat(checkout.getOrders()).allMatch(order -> order.getCustomerId().equals(CUSTOMER_ID)
                    && order.getCustomerDisplayName().equals(DISPLAY_NAME) && order.getCreatedAt().equals(NOW));
            assertThat(checkout.getCustomerId()).isEqualTo(CUSTOMER_ID);
            assertThat(checkout.getCreatedAt()).isEqualTo(NOW);
            assertThat(response.orders()).extracting(OrderResponse::id)
                    .containsExactlyElementsOf(checkout.getOrders().stream().map(CustomerOrder::getId).toList());
        }

        @Test
        void usesTheCataloguePricesAndComputesTheTotals() {
            cartContains(item(BAKERY, BREAD, 2), item(BAKERY, WRAPPING, 1), item(BUTCHER, STEAK, 1));

            CheckoutResponse response = create(onSite(slotFor(BAKERY), slotFor(BUTCHER)));

            CustomerOrder bakeryOrder = savedCheckout().getOrders().getFirst();
            assertThat(bakeryOrder.getLines())
                    .extracting(OrderLine::getLabel, OrderLine::getUnitPrice, OrderLine::getQuantity,
                            OrderLine::getLineTotal)
                    .containsExactly(tuple("Bread", 250L, 2, 500L), tuple("Gift wrapping", 100L, 1, 100L));
            assertThat(bakeryOrder.getTotalAmount()).isEqualTo(600);
            assertThat(response.totalCents()).isEqualTo(1800);
            assertThat(response.orders()).extracting(OrderResponse::totalCents).containsExactly(600L, 1200L);
        }

        @Test
        void ordersAreConfirmedToPayWithTheChosenSlotAndAHistoryLine() {
            cartContains(item(BAKERY, BREAD, 1));
            Slot slot = slotFor(BAKERY);

            create(onSite(slot));

            CustomerOrder order = savedCheckout().getOrders().getFirst();
            assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
            assertThat(order.getPaymentStatus()).isEqualTo(PaymentStatus.TO_PAY);
            assertThat(order.getPaymentMode()).isEqualTo(PaymentMode.ON_SITE);
            assertThat(order.getPickupSlotStart()).isEqualTo(slot.pickupSlotStart());
            assertThat(order.getPickupSlotEnd()).isEqualTo(slot.pickupSlotEnd());
            assertThat(order.getPickupCode()).matches("\\d{6}");
            assertThat(order.getHistory())
                    .extracting(OrderStatusHistory::getToStatus, OrderStatusHistory::getActorId,
                            OrderStatusHistory::getActorRole, OrderStatusHistory::getChangedAt)
                    .containsExactly(tuple(OrderStatus.CONFIRMED, CUSTOMER_ID, OrderService.CUSTOMER_ROLE, NOW));
        }

        @Test
        void reservesOnlyTheStockManagedArticlesOfEachOrderBeforeSaving() {
            cartContains(item(BAKERY, BREAD, 2), item(BAKERY, WRAPPING, 1), item(BUTCHER, STEAK, 1));

            create(onSite(slotFor(BAKERY), slotFor(BUTCHER)));

            List<CustomerOrder> saved = savedCheckout().getOrders();
            InOrder inOrder = inOrder(storeService, orders);
            inOrder.verify(storeService).reserveStock(saved.get(0).getId(), List.of(new StockLine(BREAD.id(), 2)));
            inOrder.verify(storeService).reserveStock(saved.get(1).getId(), List.of(new StockLine(STEAK.id(), 1)));
            inOrder.verify(orders).saveOrdersAndClearCart(any(), eq(cart));
            verify(storeService, never()).releaseStock(any());
        }

        @Test
        void everyOrderGetsItsOwnIdAndTheCheckoutAFingerprint() {
            cartContains(item(BAKERY, BREAD, 1), item(BUTCHER, STEAK, 1));

            create(onSite(slotFor(BAKERY), slotFor(BUTCHER)));

            Checkout checkout = savedCheckout();
            assertThat(checkout.getOrders()).extracting(CustomerOrder::getId).doesNotHaveDuplicates()
                    .doesNotContainNull();
            assertThat(checkout.getRequestHash()).isEqualTo(OrderService.fingerprint(checkout));
        }

        @Test
        void acceptsASlotThatStartsExactlyAtTheMinimalLeadTime() {
            cartContains(item(BAKERY, BREAD, 1));
            Slot slot = new Slot(BAKERY.id(), NOW.plus(Duration.ofMinutes(MIN_LEAD_MINUTES)),
                    NOW.plus(Duration.ofHours(1)));

            assertThat(create(onSite(slot)).orders()).hasSize(1);
        }

        @Test
        void acceptsOnlinePaymentWhenItIsEnabled() {
            service = newService(true);
            cartContains(item(BAKERY, BREAD, 1));

            create(request(PaymentMode.ONLINE, slotFor(BAKERY)));

            assertThat(savedCheckout().getOrders().getFirst().getPaymentMode()).isEqualTo(PaymentMode.ONLINE);
        }
    }

    @Nested
    class Fingerprint {

        private Checkout checkout(int breadQuantity) {
            Checkout checkout = new Checkout(CUSTOMER_ID, NOW);
            CustomerOrder order = new CustomerOrder(UUID.randomUUID(), CUSTOMER_ID, DISPLAY_NAME, BAKERY.id(),
                    BAKERY.name(), NOW);
            order.setPickupSlot(NOW.plus(Duration.ofHours(1)), NOW.plus(Duration.ofMinutes(90)));
            order.setPaymentMode(PaymentMode.ON_SITE);
            order.addLine(new OrderLine(BREAD.id(), BREAD.name(), BREAD.priceCents(), breadQuantity));
            checkout.addOrder(order);
            return checkout;
        }

        @Test
        void isAHexSha256ThatDependsOnlyOnWhatWasOrdered() {
            String first = OrderService.fingerprint(checkout(2));

            assertThat(first).matches("[0-9a-f]{64}");
            // Other order ids, same content: same fingerprint (a replayed request is recognised)
            assertThat(OrderService.fingerprint(checkout(2))).isEqualTo(first);
            assertThat(OrderService.fingerprint(checkout(3))).isNotEqualTo(first);
        }
    }

    @Nested
    class PaymentMode422 {

        @Test
        void refusesOnlinePaymentWhileItIsDisabled() {
            CreateOrderRequest online = request(PaymentMode.ONLINE, slotFor(BAKERY));

            assertThatThrownBy(() -> create(online)).isInstanceOf(PaymentModeNotAllowedException.class);
            verifyNoInteractions(carts, storeService, orders);
        }

        @Test
        void refusesWalletPaymentEvenWhenOnlineIsEnabled() {
            service = newService(true);
            CreateOrderRequest wallet = request(PaymentMode.WALLET, slotFor(BAKERY));

            assertThatThrownBy(() -> create(wallet)).isInstanceOf(PaymentModeNotAllowedException.class);
        }
    }

    @Nested
    class Cart400 {

        @Test
        void refusesWhenTheCustomerHasNoCart() {
            when(carts.read(CUSTOMER_ID)).thenReturn(CartContent.empty(CUSTOMER_ID));
            CreateOrderRequest request = onSite(slotFor(BAKERY));

            assertThatThrownBy(() -> create(request)).isInstanceOf(EmptyCartException.class);
            verifyNoInteractions(storeService, orders);
        }
    }

    @Nested
    class PickupSlot400 {

        @Test
        void refusesWhenASlotIsMissingForAStoreOfTheCart() {
            cartContains(item(BAKERY, BREAD, 1), item(BUTCHER, STEAK, 1));
            CreateOrderRequest request = onSite(slotFor(BAKERY));

            assertThatThrownBy(() -> create(request))
                    .isInstanceOf(InvalidPickupSlotException.class)
                    .hasMessageContaining("missing").hasMessageContaining(BUTCHER.id().toString());
            verifyNoInteractions(storeService);
        }

        @Test
        void refusesASlotForAStoreThatIsNotInTheCart() {
            cartContains(item(BAKERY, BREAD, 1));
            CreateOrderRequest request = onSite(slotFor(BAKERY), slotFor(BUTCHER));

            assertThatThrownBy(() -> create(request))
                    .isInstanceOf(InvalidPickupSlotException.class)
                    .hasMessageContaining("not in the cart");
        }

        @Test
        void refusesTwoSlotsForTheSameStore() {
            cartContains(item(BAKERY, BREAD, 1));
            CreateOrderRequest request = onSite(slotFor(BAKERY), slotFor(BAKERY));

            assertThatThrownBy(() -> create(request))
                    .isInstanceOf(InvalidPickupSlotException.class)
                    .hasMessageContaining("Several");
        }

        @Test
        void refusesASlotInThePast() {
            cartContains(item(BAKERY, BREAD, 1));
            Slot past = new Slot(BAKERY.id(), NOW.minus(Duration.ofHours(2)), NOW.minus(Duration.ofHours(1)));
            CreateOrderRequest request = onSite(past);

            assertThatThrownBy(() -> create(request))
                    .isInstanceOf(InvalidPickupSlotException.class)
                    .hasMessageContaining("30 minutes");
            assertNothingSaved();
        }

        @Test
        void refusesASlotThatStartsBeforeTheMinimalLeadTime() {
            cartContains(item(BAKERY, BREAD, 1));
            Slot tooSoon = new Slot(BAKERY.id(), NOW.plus(Duration.ofMinutes(29)), NOW.plus(Duration.ofHours(1)));
            CreateOrderRequest request = onSite(tooSoon);

            assertThatThrownBy(() -> create(request)).isInstanceOf(InvalidPickupSlotException.class);
        }

        @Test
        void refusesASlotThatEndsBeforeItStarts() {
            cartContains(item(BAKERY, BREAD, 1));
            Slot reversed = new Slot(BAKERY.id(), NOW.plus(Duration.ofHours(2)), NOW.plus(Duration.ofHours(1)));
            CreateOrderRequest request = onSite(reversed);

            assertThatThrownBy(() -> create(request))
                    .isInstanceOf(InvalidPickupSlotException.class)
                    .hasMessageContaining("start before it ends");
        }

        @Test
        void refusesAnEmptySlot() {
            cartContains(item(BAKERY, BREAD, 1));
            Instant start = NOW.plus(Duration.ofHours(1));
            CreateOrderRequest request = onSite(new Slot(BAKERY.id(), start, start));

            assertThatThrownBy(() -> create(request))
                    .isInstanceOf(InvalidPickupSlotException.class)
                    .hasMessageContaining("start before it ends");
        }
    }

    @Nested
    class Catalogue404And409 {

        @Test
        void refusesWhenAStoreIsUnknownOrDisabled() {
            cartContains(item(BAKERY, BREAD, 1));
            when(storeService.findActiveStore(BAKERY.id())).thenReturn(Optional.empty());
            CreateOrderRequest request = onSite(slotFor(BAKERY));

            assertThatThrownBy(() -> create(request))
                    .isInstanceOf(StoreNotFoundException.class)
                    .hasMessageContaining(BAKERY.id().toString());
            verify(storeService, never()).reserveStock(any(), any());
            assertNothingSaved();
        }

        @Test
        void listsEveryUnpublishedArticleOfEveryStore() {
            CatalogArticle unpublishedCake = new CatalogArticle(UUID.randomUUID(), "Cake", 900, true, true);
            CatalogArticle unpublishedHam = new CatalogArticle(UUID.randomUUID(), "Ham", 500, true, true);
            cartContains(item(BAKERY, BREAD, 1), item(BAKERY, unpublishedCake, 1), item(BUTCHER, unpublishedHam, 1));
            CreateOrderRequest request = onSite(slotFor(BAKERY), slotFor(BUTCHER));

            assertThatThrownBy(() -> create(request))
                    .isInstanceOfSatisfying(UnavailableArticlesException.class, e -> assertThat(e.getArticleIds())
                            .containsExactly(unpublishedCake.id(), unpublishedHam.id()));
            verify(storeService, never()).reserveStock(any(), any());
            assertNothingSaved();
        }

        @Test
        void insufficientStockSavesNothingAndKeepsTheCart() {
            cartContains(item(BAKERY, BREAD, 50));
            doThrow(new InsufficientStockException(List.of(BREAD.id())))
                    .when(storeService).reserveStock(any(), any());
            CreateOrderRequest request = onSite(slotFor(BAKERY));

            assertThatThrownBy(() -> create(request)).isInstanceOf(InsufficientStockException.class);
            assertNothingSaved();
        }

        @Test
        void aLineTotalThatOverflowsIsRefusedBeforeAnyReservation() {
            CatalogArticle priceless = new CatalogArticle(UUID.randomUUID(), "Priceless", Long.MAX_VALUE, true, true);
            when(storeService.findPublishedArticles(BAKERY.id())).thenReturn(List.of(priceless));
            cartContains(item(BAKERY, priceless, 2));
            CreateOrderRequest request = onSite(slotFor(BAKERY));

            assertThatThrownBy(() -> create(request)).isInstanceOf(ArithmeticException.class);
            verify(storeService, never()).reserveStock(any(), any());
            assertNothingSaved();
        }
    }

    @Nested
    class Failures {

        @Test
        void storeServiceDownWhileReadingTheCatalogueSavesNothing() {
            cartContains(item(BAKERY, BREAD, 1));
            when(storeService.findActiveStore(BAKERY.id()))
                    .thenThrow(new StoreServiceUnavailableException("down", null));
            CreateOrderRequest request = onSite(slotFor(BAKERY));

            assertThatThrownBy(() -> create(request)).isInstanceOf(StoreServiceUnavailableException.class);
            verify(storeService, never()).reserveStock(any(), any());
            assertNothingSaved();
        }

        @Test
        void storeServiceDownWhileReservingSavesNothing() {
            cartContains(item(BAKERY, BREAD, 1));
            doThrow(new StoreServiceUnavailableException("timeout", null))
                    .when(storeService).reserveStock(any(), any());
            CreateOrderRequest request = onSite(slotFor(BAKERY));

            assertThatThrownBy(() -> create(request)).isInstanceOf(StoreServiceUnavailableException.class);
            assertNothingSaved();
        }
    }

    /** Nothing was saved: the stock reserved for the orders must go back on sale. */
    @Nested
    class ReleaseOnFailure {

        private final ArgumentCaptor<UUID> reservedOrderIds = ArgumentCaptor.forClass(UUID.class);

        /** A cart with two stores: the bakery order is reserved first, then the butcher order. */
        private final CreateOrderRequest twoStores = onSite(slotFor(BAKERY), slotFor(BUTCHER));

        @BeforeEach
        void cartWithTwoStores() {
            cartContains(item(BAKERY, BREAD, 1), item(BUTCHER, STEAK, 1));
        }

        private List<UUID> idsOfReservedOrders() {
            verify(storeService, times(2)).reserveStock(reservedOrderIds.capture(), any());
            return reservedOrderIds.getAllValues();
        }

        @Test
        void aFailedSecondReservationReleasesTheFirstOrder() {
            doThrow(new InsufficientStockException(List.of(STEAK.id())))
                    .when(storeService).reserveStock(any(), eq(List.of(new StockLine(STEAK.id(), 1))));

            assertThatThrownBy(() -> create(twoStores)).isInstanceOf(InsufficientStockException.class);

            List<UUID> orderIds = idsOfReservedOrders();
            verify(storeService).releaseStock(orderIds.get(0));
            // The failed order is released too: after a timeout we cannot know if it was reserved
            verify(storeService).releaseStock(orderIds.get(1));
            assertNothingSaved();
        }

        @Test
        void aFailedSaveReleasesEveryOrder() {
            doThrow(new IllegalStateException("database down")).when(orders).saveOrdersAndClearCart(any(), any());

            assertThatThrownBy(() -> create(twoStores)).isInstanceOf(IllegalStateException.class);

            idsOfReservedOrders().forEach(orderId -> verify(storeService).releaseStock(orderId));
        }

        @Test
        void aCartChangedDuringTheOrderReleasesEveryOrder() {
            doThrow(new CartModifiedException()).when(orders).saveOrdersAndClearCart(any(), any());

            assertThatThrownBy(() -> create(twoStores)).isInstanceOf(CartModifiedException.class);

            idsOfReservedOrders().forEach(orderId -> verify(storeService).releaseStock(orderId));
        }

        @Test
        void aFailedReleaseKeepsTheFirstErrorAndTriesTheOtherOrders() {
            IllegalStateException saveError = new IllegalStateException("database down");
            doThrow(saveError).when(orders).saveOrdersAndClearCart(any(), any());
            StoreServiceUnavailableException releaseError = new StoreServiceUnavailableException("down", null);
            doThrow(releaseError).doNothing().when(storeService).releaseStock(any());

            assertThatThrownBy(() -> create(twoStores))
                    .isSameAs(saveError)
                    .satisfies(e -> assertThat(e.getSuppressed()).containsExactly(releaseError));

            verify(storeService, times(2)).releaseStock(any());
        }
    }
}
