package com.shoploc.order.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.shoploc.order.application.port.in.CreateOrderCommand;
import com.shoploc.order.application.port.in.CreateOrderCommand.RequestedSlot;
import com.shoploc.order.application.port.out.CartPort;
import com.shoploc.order.application.port.out.CatalogPort;
import com.shoploc.order.application.port.out.OrderRepository;
import com.shoploc.order.application.port.out.StockReservationPort;
import com.shoploc.order.application.port.out.StoreServiceUnavailableException;
import com.shoploc.order.application.port.out.TransactionPort;
import com.shoploc.order.domain.Article;
import com.shoploc.order.domain.Cart;
import com.shoploc.order.domain.CartItem;
import com.shoploc.order.domain.Checkout;
import com.shoploc.order.domain.Customer;
import com.shoploc.order.domain.Order;
import com.shoploc.order.domain.OrderStatus;
import com.shoploc.order.domain.PaymentMode;
import com.shoploc.order.domain.PaymentStatus;
import com.shoploc.order.domain.Store;
import com.shoploc.order.domain.exception.CartModifiedException;
import com.shoploc.order.domain.exception.EmptyCartException;
import com.shoploc.order.domain.exception.InsufficientStockException;
import com.shoploc.order.domain.exception.InvalidPickupSlotException;
import com.shoploc.order.domain.exception.PaymentModeNotAllowedException;
import com.shoploc.order.domain.exception.StoreNotFoundException;
import com.shoploc.order.domain.exception.UnavailableArticlesException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

class CreateOrderServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T08:00:00Z");
    private static final Duration MIN_LEAD = Duration.ofMinutes(30);
    private static final Customer CUSTOMER = new Customer(UUID.randomUUID(), "Client");

    private static final Store BAKERY = new Store(UUID.randomUUID(), "Bakery");
    private static final Store BUTCHER = new Store(UUID.randomUUID(), "Butcher");
    private static final Article BREAD = new Article(UUID.randomUUID(), "Bread", 250, true, true);
    private static final Article WRAPPING = new Article(UUID.randomUUID(), "Gift wrapping", 100, false, true);
    private static final Article STEAK = new Article(UUID.randomUUID(), "Steak", 1200, true, true);

    private final CartPort carts = mock(CartPort.class);
    private final CatalogPort catalog = mock(CatalogPort.class);
    private final StockReservationPort stockReservation = mock(StockReservationPort.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    /** Runs the work directly: enough to check what happens inside the transaction. */
    private final TransactionPort transaction = Runnable::run;
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private CreateOrderService service = newService(false);

    private CreateOrderService newService(boolean onlinePaymentEnabled) {
        return new CreateOrderService(carts, catalog, stockReservation, orders, transaction, clock,
                new OrderSettings(MIN_LEAD, onlinePaymentEnabled));
    }

    @BeforeEach
    void catalogKnowsBothStores() {
        when(catalog.findActiveStore(BAKERY.id())).thenReturn(Optional.of(BAKERY));
        when(catalog.findActiveStore(BUTCHER.id())).thenReturn(Optional.of(BUTCHER));
        when(catalog.findPublishedArticles(BAKERY.id())).thenReturn(List.of(BREAD, WRAPPING));
        when(catalog.findPublishedArticles(BUTCHER.id())).thenReturn(List.of(STEAK));
    }

    /** The cart returned by the storage; its version must be the one used to empty it. */
    private Cart cart;

    private void cartContains(CartItem... items) {
        cart = new Cart(CUSTOMER.id(), List.of(items), 3);
        when(carts.findByCustomerId(CUSTOMER.id())).thenReturn(Optional.of(cart));
    }

    private static CartItem item(Store store, Article article, int quantity) {
        return new CartItem(store.id(), article.id(), quantity);
    }

    /** A valid slot: one hour from now, for 30 minutes. */
    private static RequestedSlot slotFor(Store store) {
        return new RequestedSlot(store.id(), NOW.plus(Duration.ofHours(1)), NOW.plus(Duration.ofMinutes(90)));
    }

    private static CreateOrderCommand command(PaymentMode paymentMode, RequestedSlot... slots) {
        return new CreateOrderCommand(CUSTOMER, List.of(slots), paymentMode);
    }

    private static CreateOrderCommand onSite(RequestedSlot... slots) {
        return command(PaymentMode.ON_SITE, slots);
    }

    private void assertNothingSaved() {
        verify(orders, never()).save(any());
        verify(carts, never()).clear(any());
    }

    @Nested
    class WhenEverythingIsValid {

        @Test
        void createsOneOrderPerStoreLinkedToTheSameCheckout() {
            cartContains(item(BAKERY, BREAD, 2), item(BUTCHER, STEAK, 1), item(BAKERY, WRAPPING, 1));

            Checkout checkout = service.createOrder(onSite(slotFor(BAKERY), slotFor(BUTCHER)));

            assertThat(checkout.orders()).hasSize(2);
            assertThat(checkout.orders()).allMatch(order -> order.checkoutId().equals(checkout.id()));
            assertThat(checkout.orders()).extracting(Order::store).containsExactly(BAKERY, BUTCHER);
            assertThat(checkout.customerId()).isEqualTo(CUSTOMER.id());
            assertThat(checkout.createdAt()).isEqualTo(NOW);
        }

        @Test
        void usesTheCataloguePricesAndComputesTheTotals() {
            cartContains(item(BAKERY, BREAD, 2), item(BAKERY, WRAPPING, 1), item(BUTCHER, STEAK, 1));

            Checkout checkout = service.createOrder(onSite(slotFor(BAKERY), slotFor(BUTCHER)));

            Order bakeryOrder = checkout.orders().getFirst();
            assertThat(bakeryOrder.lines()).extracting("label", "unitPriceCents", "quantity")
                    .containsExactly(
                            org.assertj.core.groups.Tuple.tuple("Bread", 250L, 2),
                            org.assertj.core.groups.Tuple.tuple("Gift wrapping", 100L, 1));
            assertThat(bakeryOrder.totalCents()).isEqualTo(600);
            assertThat(checkout.totalCents()).isEqualTo(1800);
        }

        @Test
        void ordersAreConfirmedToPayWithTheChosenSlot() {
            cartContains(item(BAKERY, BREAD, 1));
            RequestedSlot slot = slotFor(BAKERY);

            Order order = service.createOrder(onSite(slot)).orders().getFirst();

            assertThat(order.status()).isEqualTo(OrderStatus.CONFIRMED);
            assertThat(order.paymentStatus()).isEqualTo(PaymentStatus.TO_PAY);
            assertThat(order.pickupSlot().start()).isEqualTo(slot.start());
            assertThat(order.pickupSlot().end()).isEqualTo(slot.end());
            assertThat(order.pickupCode()).matches("\\d{6}");
        }

        @Test
        void reservesTheStockOfEachOrderBeforeSavingThenEmptiesTheCart() {
            cartContains(item(BAKERY, BREAD, 1), item(BUTCHER, STEAK, 1));

            Checkout checkout = service.createOrder(onSite(slotFor(BAKERY), slotFor(BUTCHER)));

            InOrder inOrder = inOrder(stockReservation, orders, carts);
            inOrder.verify(stockReservation).reserve(checkout.orders().get(0));
            inOrder.verify(stockReservation).reserve(checkout.orders().get(1));
            inOrder.verify(orders).save(checkout);
            inOrder.verify(carts).clear(cart);
            verify(stockReservation, never()).release(any());
        }

        @Test
        void acceptsASlotThatStartsExactlyAtTheMinimalLeadTime() {
            cartContains(item(BAKERY, BREAD, 1));
            RequestedSlot slot = new RequestedSlot(BAKERY.id(), NOW.plus(MIN_LEAD), NOW.plus(Duration.ofHours(1)));

            assertThat(service.createOrder(onSite(slot)).orders()).hasSize(1);
        }

        @Test
        void acceptsOnlinePaymentWhenItIsEnabled() {
            service = newService(true);
            cartContains(item(BAKERY, BREAD, 1));

            Checkout checkout = service.createOrder(command(PaymentMode.ONLINE, slotFor(BAKERY)));

            assertThat(checkout.orders().getFirst().paymentMode()).isEqualTo(PaymentMode.ONLINE);
        }
    }

    @Nested
    class PaymentMode422 {

        @Test
        void refusesOnlinePaymentWhileItIsDisabled() {
            CreateOrderCommand online = command(PaymentMode.ONLINE, slotFor(BAKERY));

            assertThatThrownBy(() -> service.createOrder(online)).isInstanceOf(PaymentModeNotAllowedException.class);
            verifyNoInteractions(carts, catalog, stockReservation, orders);
        }

        @Test
        void refusesWalletPaymentEvenWhenOnlineIsEnabled() {
            service = newService(true);
            CreateOrderCommand wallet = command(PaymentMode.WALLET, slotFor(BAKERY));

            assertThatThrownBy(() -> service.createOrder(wallet)).isInstanceOf(PaymentModeNotAllowedException.class);
        }
    }

    @Nested
    class Cart400 {

        @Test
        void refusesWhenTheCustomerHasNoCart() {
            when(carts.findByCustomerId(CUSTOMER.id())).thenReturn(Optional.empty());
            CreateOrderCommand command = onSite(slotFor(BAKERY));

            assertThatThrownBy(() -> service.createOrder(command)).isInstanceOf(EmptyCartException.class);
            verifyNoInteractions(catalog, stockReservation);
        }

        @Test
        void refusesAnEmptyCart() {
            cartContains();
            CreateOrderCommand command = onSite(slotFor(BAKERY));

            assertThatThrownBy(() -> service.createOrder(command)).isInstanceOf(EmptyCartException.class);
            assertNothingSaved();
        }
    }

    @Nested
    class PickupSlot400 {

        @Test
        void refusesWhenASlotIsMissingForAStoreOfTheCart() {
            cartContains(item(BAKERY, BREAD, 1), item(BUTCHER, STEAK, 1));
            CreateOrderCommand command = onSite(slotFor(BAKERY));

            assertThatThrownBy(() -> service.createOrder(command))
                    .isInstanceOf(InvalidPickupSlotException.class)
                    .hasMessageContaining("missing").hasMessageContaining(BUTCHER.id().toString());
            verifyNoInteractions(catalog, stockReservation);
        }

        @Test
        void refusesASlotForAStoreThatIsNotInTheCart() {
            cartContains(item(BAKERY, BREAD, 1));
            CreateOrderCommand command = onSite(slotFor(BAKERY), slotFor(BUTCHER));

            assertThatThrownBy(() -> service.createOrder(command))
                    .isInstanceOf(InvalidPickupSlotException.class)
                    .hasMessageContaining("not in the cart");
        }

        @Test
        void refusesTwoSlotsForTheSameStore() {
            cartContains(item(BAKERY, BREAD, 1));
            CreateOrderCommand command = onSite(slotFor(BAKERY), slotFor(BAKERY));

            assertThatThrownBy(() -> service.createOrder(command))
                    .isInstanceOf(InvalidPickupSlotException.class)
                    .hasMessageContaining("Several");
        }

        @Test
        void refusesASlotInThePast() {
            cartContains(item(BAKERY, BREAD, 1));
            RequestedSlot past = new RequestedSlot(BAKERY.id(), NOW.minus(Duration.ofHours(2)), NOW.minus(Duration.ofHours(1)));
            CreateOrderCommand command = onSite(past);

            assertThatThrownBy(() -> service.createOrder(command))
                    .isInstanceOf(InvalidPickupSlotException.class)
                    .hasMessageContaining("30 minutes");
            assertNothingSaved();
        }

        @Test
        void refusesASlotThatStartsBeforeTheMinimalLeadTime() {
            cartContains(item(BAKERY, BREAD, 1));
            RequestedSlot tooSoon = new RequestedSlot(BAKERY.id(), NOW.plus(Duration.ofMinutes(29)), NOW.plus(Duration.ofHours(1)));
            CreateOrderCommand command = onSite(tooSoon);

            assertThatThrownBy(() -> service.createOrder(command)).isInstanceOf(InvalidPickupSlotException.class);
        }

        @Test
        void refusesASlotThatEndsBeforeItStarts() {
            cartContains(item(BAKERY, BREAD, 1));
            RequestedSlot reversed = new RequestedSlot(BAKERY.id(), NOW.plus(Duration.ofHours(2)), NOW.plus(Duration.ofHours(1)));
            CreateOrderCommand command = onSite(reversed);

            assertThatThrownBy(() -> service.createOrder(command))
                    .isInstanceOf(InvalidPickupSlotException.class)
                    .hasMessageContaining("start before it ends");
        }
    }

    @Nested
    class Catalogue404And409 {

        @Test
        void refusesWhenAStoreIsUnknownOrDisabled() {
            cartContains(item(BAKERY, BREAD, 1));
            when(catalog.findActiveStore(BAKERY.id())).thenReturn(Optional.empty());
            CreateOrderCommand command = onSite(slotFor(BAKERY));

            assertThatThrownBy(() -> service.createOrder(command))
                    .isInstanceOf(StoreNotFoundException.class)
                    .hasMessageContaining(BAKERY.id().toString());
            verifyNoInteractions(stockReservation);
            assertNothingSaved();
        }

        @Test
        void listsEveryUnpublishedArticleOfEveryStore() {
            Article unpublishedCake = new Article(UUID.randomUUID(), "Cake", 900, true, true);
            Article unpublishedHam = new Article(UUID.randomUUID(), "Ham", 500, true, true);
            cartContains(item(BAKERY, BREAD, 1), item(BAKERY, unpublishedCake, 1), item(BUTCHER, unpublishedHam, 1));
            CreateOrderCommand command = onSite(slotFor(BAKERY), slotFor(BUTCHER));

            assertThatThrownBy(() -> service.createOrder(command))
                    .isInstanceOfSatisfying(UnavailableArticlesException.class, e -> assertThat(e.getArticleIds())
                            .containsExactly(unpublishedCake.id(), unpublishedHam.id()));
            verifyNoInteractions(stockReservation);
            assertNothingSaved();
        }

        @Test
        void insufficientStockSavesNothingAndKeepsTheCart() {
            cartContains(item(BAKERY, BREAD, 50));
            doThrow(new InsufficientStockException(List.of(BREAD.id()))).when(stockReservation).reserve(any());
            CreateOrderCommand command = onSite(slotFor(BAKERY));

            assertThatThrownBy(() -> service.createOrder(command)).isInstanceOf(InsufficientStockException.class);
            assertNothingSaved();
        }
    }

    @Nested
    class Failures {

        @Test
        void storeServiceDownWhileReadingTheCatalogueSavesNothing() {
            cartContains(item(BAKERY, BREAD, 1));
            when(catalog.findActiveStore(BAKERY.id()))
                    .thenThrow(new StoreServiceUnavailableException("down", null));
            CreateOrderCommand command = onSite(slotFor(BAKERY));

            assertThatThrownBy(() -> service.createOrder(command)).isInstanceOf(StoreServiceUnavailableException.class);
            verifyNoInteractions(stockReservation);
            assertNothingSaved();
        }

        @Test
        void storeServiceDownWhileReservingSavesNothing() {
            cartContains(item(BAKERY, BREAD, 1));
            doThrow(new StoreServiceUnavailableException("timeout", null)).when(stockReservation).reserve(any());
            CreateOrderCommand command = onSite(slotFor(BAKERY));

            assertThatThrownBy(() -> service.createOrder(command)).isInstanceOf(StoreServiceUnavailableException.class);
            assertNothingSaved();
        }

        @Test
        void theCartIsNotEmptiedWhenTheSaveFails() {
            cartContains(item(BAKERY, BREAD, 1));
            doThrow(new IllegalStateException("database down")).when(orders).save(any());
            CreateOrderCommand command = onSite(slotFor(BAKERY));

            assertThatThrownBy(() -> service.createOrder(command)).isInstanceOf(IllegalStateException.class);
            verify(carts, never()).clear(any());
        }

        @Test
        void theSaveAndTheCartClearRunInTheSameTransaction() {
            TransactionPort recordingTransaction = mock(TransactionPort.class);
            service = new CreateOrderService(carts, catalog, stockReservation, orders, recordingTransaction, clock,
                    new OrderSettings(MIN_LEAD, false));
            cartContains(item(BAKERY, BREAD, 1));

            service.createOrder(onSite(slotFor(BAKERY)));

            ArgumentCaptor<Runnable> work = ArgumentCaptor.forClass(Runnable.class);
            verify(recordingTransaction, times(1)).inTransaction(work.capture());
            assertNothingSaved();
            work.getValue().run();
            verify(orders).save(any());
            verify(carts).clear(cart);
        }
    }

    /** Nothing was saved: the stock reserved for the orders must go back on sale. */
    @Nested
    class ReleaseOnFailure {

        private final ArgumentCaptor<Order> reservedOrders = ArgumentCaptor.forClass(Order.class);

        /** A cart with two stores: the bakery order is reserved first, then the butcher order. */
        private final CreateOrderCommand twoStores = onSite(slotFor(BAKERY), slotFor(BUTCHER));

        @BeforeEach
        void cartWithTwoStores() {
            cartContains(item(BAKERY, BREAD, 1), item(BUTCHER, STEAK, 1));
        }

        private List<UUID> idsOfReservedOrders() {
            verify(stockReservation, times(2)).reserve(reservedOrders.capture());
            return reservedOrders.getAllValues().stream().map(Order::id).toList();
        }

        @Test
        void aFailedSecondReservationReleasesTheFirstOrder() {
            doThrow(new InsufficientStockException(List.of(STEAK.id())))
                    .when(stockReservation).reserve(argThat(order -> order.store().equals(BUTCHER)));

            assertThatThrownBy(() -> service.createOrder(twoStores)).isInstanceOf(InsufficientStockException.class);

            List<UUID> orderIds = idsOfReservedOrders();
            verify(stockReservation).release(orderIds.get(0));
            // The failed order is released too: after a timeout we cannot know if it was reserved
            verify(stockReservation).release(orderIds.get(1));
            assertNothingSaved();
        }

        @Test
        void aFailedSaveReleasesEveryOrder() {
            doThrow(new IllegalStateException("database down")).when(orders).save(any());

            assertThatThrownBy(() -> service.createOrder(twoStores)).isInstanceOf(IllegalStateException.class);

            idsOfReservedOrders().forEach(orderId -> verify(stockReservation).release(orderId));
        }

        @Test
        void aCartChangedDuringTheOrderReleasesEveryOrder() {
            doThrow(new CartModifiedException()).when(carts).clear(any());

            assertThatThrownBy(() -> service.createOrder(twoStores)).isInstanceOf(CartModifiedException.class);

            idsOfReservedOrders().forEach(orderId -> verify(stockReservation).release(orderId));
        }

        @Test
        void aFailedReleaseKeepsTheFirstErrorAndTriesTheOtherOrders() {
            IllegalStateException saveError = new IllegalStateException("database down");
            doThrow(saveError).when(orders).save(any());
            StoreServiceUnavailableException releaseError = new StoreServiceUnavailableException("down", null);
            doThrow(releaseError).doNothing().when(stockReservation).release(any());

            assertThatThrownBy(() -> service.createOrder(twoStores))
                    .isSameAs(saveError)
                    .satisfies(e -> assertThat(e.getSuppressed()).containsExactly(releaseError));

            verify(stockReservation, times(2)).release(any());
        }
    }

    @Test
    void settingsRefuseANegativeLeadTime() {
        Duration negative = Duration.ofMinutes(-1);

        assertThatThrownBy(() -> new OrderSettings(negative, false)).isInstanceOf(IllegalArgumentException.class);
    }
}
