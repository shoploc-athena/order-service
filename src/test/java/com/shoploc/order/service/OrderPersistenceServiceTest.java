package com.shoploc.order.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.shoploc.order.entity.Checkout;
import com.shoploc.order.exception.CartModifiedException;
import com.shoploc.order.repository.CheckoutRepository;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/** The transaction itself (rollback of the orders when the cart changed) is checked in CreateOrderApiIntegrationTest. */
class OrderPersistenceServiceTest {

    private static final UUID CUSTOMER_ID = UUID.randomUUID();

    private final CheckoutRepository checkoutRepository = mock(CheckoutRepository.class);
    private final CartPersistenceService carts = mock(CartPersistenceService.class);
    private final OrderPersistenceService service = new OrderPersistenceService(checkoutRepository, carts);

    private final Checkout checkout = new Checkout(CUSTOMER_ID, Instant.parse("2026-12-18T08:00:00Z"));
    private final CartContent cart = new CartContent(CUSTOMER_ID, 2, List.of());

    @Test
    void savesTheOrdersThenEmptiesTheCart() {
        service.saveOrdersAndClearCart(checkout, cart);

        InOrder inOrder = inOrder(checkoutRepository, carts);
        inOrder.verify(checkoutRepository).save(checkout);
        inOrder.verify(carts).clear(cart);
    }

    @Test
    void aCartChangedMeanwhileFailsTheWholeSave() {
        doThrow(new CartModifiedException()).when(carts).clear(cart);

        assertThatThrownBy(() -> service.saveOrdersAndClearCart(checkout, cart))
                .isInstanceOf(CartModifiedException.class);
    }
}
