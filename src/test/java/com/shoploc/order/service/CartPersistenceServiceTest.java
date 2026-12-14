package com.shoploc.order.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.shoploc.order.entity.Cart;
import com.shoploc.order.entity.CartItem;
import com.shoploc.order.exception.CartModifiedException;
import com.shoploc.order.repository.CartItemRepository;
import com.shoploc.order.repository.CartRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/** The optimistic locking of the cart. The real SQL runs in the integration tests (CartApiIntegrationTest). */
class CartPersistenceServiceTest {

    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID CART_ID = UUID.randomUUID();
    private static final UUID BAKERY = UUID.randomUUID();
    private static final UUID BREAD = UUID.randomUUID();

    private final CartRepository cartRepository = mock(CartRepository.class);
    private final CartItemRepository cartItemRepository = mock(CartItemRepository.class);
    private final CartPersistenceService service = new CartPersistenceService(cartRepository, cartItemRepository);

    private void storedCart(long version) {
        Cart cart = mock(Cart.class);
        when(cart.getId()).thenReturn(CART_ID);
        when(cart.getVersion()).thenReturn(version);
        when(cartRepository.findByCustomerId(CUSTOMER_ID)).thenReturn(Optional.of(cart));
    }

    @Test
    void aCustomerWithoutCartReadsAnEmptyCartOfVersionZero() {
        CartContent cart = service.read(CUSTOMER_ID);

        assertThat(cart.isEmpty()).isTrue();
        assertThat(cart.version()).isZero();
        verifyNoInteractions(cartItemRepository);
    }

    @Test
    void readsTheItemsWithTheVersionOfTheCart() {
        storedCart(4);
        CartItem bread = new CartItem(BAKERY, BREAD, 2);
        when(cartItemRepository.findByCartIdOrderByStoreIdAscArticleIdAsc(CART_ID)).thenReturn(List.of(bread));

        CartContent cart = service.read(CUSTOMER_ID);

        assertThat(cart.version()).isEqualTo(4);
        assertThat(cart.items()).containsExactly(bread);
        assertThat(cart.storeIds()).containsExactly(BAKERY);
    }

    @Test
    void replacesTheItemsAfterLockingTheVersionThatWasRead() {
        storedCart(4);
        when(cartRepository.incrementVersion(CUSTOMER_ID, 4)).thenReturn(1);
        CartContent read = new CartContent(CUSTOMER_ID, 4, List.of());

        service.replaceItems(read, List.of(new CartItem(BAKERY, BREAD, 3)));

        InOrder inOrder = inOrder(cartRepository, cartItemRepository);
        inOrder.verify(cartRepository).createIfMissing(any(), eq(CUSTOMER_ID));
        inOrder.verify(cartRepository).incrementVersion(CUSTOMER_ID, 4);
        inOrder.verify(cartItemRepository).deleteByCartId(CART_ID);
        ArgumentCaptor<CartItem> saved = ArgumentCaptor.forClass(CartItem.class);
        inOrder.verify(cartItemRepository).save(saved.capture());
        assertThat(saved.getValue().getCartId()).isEqualTo(CART_ID);
        assertThat(saved.getValue().getQuantity()).isEqualTo(3);
    }

    @Test
    void refusesAChangeWhenTheCartChangedSinceItWasRead() {
        when(cartRepository.incrementVersion(CUSTOMER_ID, 4)).thenReturn(0);
        CartContent read = new CartContent(CUSTOMER_ID, 4, List.of());
        List<CartItem> items = List.of(new CartItem(BAKERY, BREAD, 3));

        assertThatThrownBy(() -> service.replaceItems(read, items)).isInstanceOf(CartModifiedException.class);
        verify(cartItemRepository, never()).deleteByCartId(any());
        verify(cartItemRepository, never()).save(any());
    }

    @Test
    void clearsTheOrderedCartOnlyIfItIsUnchanged() {
        storedCart(5);
        when(cartRepository.incrementVersion(CUSTOMER_ID, 5)).thenReturn(1);
        CartContent ordered = new CartContent(CUSTOMER_ID, 5, List.of(new CartItem(BAKERY, BREAD, 1)));

        service.clear(ordered);

        verify(cartItemRepository).deleteByCartId(CART_ID);
    }

    @Test
    void doesNotClearACartChangedDuringTheOrder() {
        when(cartRepository.incrementVersion(CUSTOMER_ID, 5)).thenReturn(0);
        CartContent ordered = new CartContent(CUSTOMER_ID, 5, List.of(new CartItem(BAKERY, BREAD, 1)));

        assertThatThrownBy(() -> service.clear(ordered)).isInstanceOf(CartModifiedException.class);
        verify(cartItemRepository, never()).deleteByCartId(any());
    }
}
