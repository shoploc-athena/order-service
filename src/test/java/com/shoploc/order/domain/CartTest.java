package com.shoploc.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CartTest {

    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID BAKERY = UUID.randomUUID();
    private static final UUID BUTCHER = UUID.randomUUID();

    @Test
    void groupsTheItemsByStore() {
        CartItem bread = new CartItem(BAKERY, UUID.randomUUID(), 2);
        CartItem steak = new CartItem(BUTCHER, UUID.randomUUID(), 1);
        CartItem croissant = new CartItem(BAKERY, UUID.randomUUID(), 4);

        Cart cart = new Cart(CUSTOMER_ID, List.of(bread, steak, croissant));

        assertThat(cart.isEmpty()).isFalse();
        assertThat(cart.storeIds()).containsExactly(BAKERY, BUTCHER);
        assertThat(cart.itemsOf(BAKERY)).containsExactly(bread, croissant);
        assertThat(cart.itemsOf(BUTCHER)).containsExactly(steak);
    }

    @Test
    void anEmptyCartHasNoStore() {
        Cart cart = new Cart(CUSTOMER_ID, List.of());

        assertThat(cart.isEmpty()).isTrue();
        assertThat(cart.storeIds()).isEmpty();
    }

    @Test
    void refusesAnInvalidItem() {
        UUID articleId = UUID.randomUUID();

        assertThatThrownBy(() -> new CartItem(BAKERY, articleId, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CartItem(null, articleId, 1)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new CartItem(BAKERY, null, 1)).isInstanceOf(NullPointerException.class);
    }
}
