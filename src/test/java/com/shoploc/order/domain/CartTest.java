package com.shoploc.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import com.shoploc.order.domain.exception.CartItemNotFoundException;
import com.shoploc.order.domain.exception.CartStoreConflictException;
import com.shoploc.order.domain.exception.InvalidQuantityException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class CartTest {

    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID BAKERY = UUID.randomUUID();
    private static final UUID BUTCHER = UUID.randomUUID();
    private static final UUID BREAD = UUID.randomUUID();
    private static final UUID CROISSANT = UUID.randomUUID();

    @Test
    void groupsTheItemsByStore() {
        CartItem bread = new CartItem(BAKERY, UUID.randomUUID(), 2);
        CartItem steak = new CartItem(BUTCHER, UUID.randomUUID(), 1);
        CartItem croissant = new CartItem(BAKERY, UUID.randomUUID(), 4);

        Cart cart = new Cart(CUSTOMER_ID, List.of(bread, steak, croissant), 0);

        assertThat(cart.isEmpty()).isFalse();
        assertThat(cart.storeIds()).containsExactly(BAKERY, BUTCHER);
        assertThat(cart.itemsOf(BAKERY)).containsExactly(bread, croissant);
        assertThat(cart.itemsOf(BUTCHER)).containsExactly(steak);
    }

    @Test
    void anEmptyCartHasNoStoreAndVersionZero() {
        Cart cart = Cart.empty(CUSTOMER_ID);

        assertThat(cart.isEmpty()).isTrue();
        assertThat(cart.storeIds()).isEmpty();
        assertThat(cart.version()).isZero();
    }

    @Test
    void refusesAnInvalidItem() {
        assertThatThrownBy(() -> new CartItem(BAKERY, BREAD, 0)).isInstanceOf(InvalidQuantityException.class);
        assertThatThrownBy(() -> new CartItem(BAKERY, BREAD, CartItem.MAX_QUANTITY + 1))
                .isInstanceOf(InvalidQuantityException.class);
        assertThatThrownBy(() -> new CartItem(null, BREAD, 1)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new CartItem(BAKERY, null, 1)).isInstanceOf(NullPointerException.class);
    }

    @Nested
    class Add {

        @Test
        void addsANewArticleAndKeepsTheVersion() {
            Cart cart = new Cart(CUSTOMER_ID, List.of(new CartItem(BAKERY, BREAD, 1)), 4);

            Cart updated = cart.add(new CartItem(BAKERY, CROISSANT, 2));

            assertThat(updated.items()).containsExactly(new CartItem(BAKERY, BREAD, 1), new CartItem(BAKERY, CROISSANT, 2));
            assertThat(updated.version()).isEqualTo(4);
            assertThat(cart.items()).hasSize(1);
        }

        @Test
        void sumsTheQuantitiesOfTheSameArticle() {
            Cart cart = Cart.empty(CUSTOMER_ID).add(new CartItem(BAKERY, BREAD, 2));

            assertThat(cart.add(new CartItem(BAKERY, BREAD, 3)).items()).containsExactly(new CartItem(BAKERY, BREAD, 5));
        }

        @Test
        void refusesASumAboveTheMaximum() {
            Cart cart = Cart.empty(CUSTOMER_ID).add(new CartItem(BAKERY, BREAD, CartItem.MAX_QUANTITY));
            CartItem oneMore = new CartItem(BAKERY, BREAD, 1);

            assertThatThrownBy(() -> cart.add(oneMore)).isInstanceOf(InvalidQuantityException.class);
        }

        @Test
        void refusesAnArticleOfAnotherStoreAndGivesTheStoreOfTheCart() {
            Cart cart = Cart.empty(CUSTOMER_ID).add(new CartItem(BAKERY, BREAD, 1));
            CartItem steak = new CartItem(BUTCHER, UUID.randomUUID(), 1);

            assertThatThrownBy(() -> cart.add(steak))
                    .isInstanceOfSatisfying(CartStoreConflictException.class,
                            e -> assertThat(e.getCartStoreId()).isEqualTo(BAKERY))
                    .hasMessageContaining("another store");
        }
    }

    @Nested
    class ChangeQuantity {

        @Test
        void replacesTheQuantity() {
            Cart cart = new Cart(CUSTOMER_ID, List.of(new CartItem(BAKERY, BREAD, 1), new CartItem(BAKERY, CROISSANT, 1)), 2);

            Cart updated = cart.changeQuantity(CROISSANT, 6);

            assertThat(updated.items()).containsExactly(new CartItem(BAKERY, BREAD, 1), new CartItem(BAKERY, CROISSANT, 6));
            assertThat(updated.version()).isEqualTo(2);
        }

        @Test
        void refusesAnArticleThatIsNotInTheCart() {
            Cart cart = Cart.empty(CUSTOMER_ID);

            assertThatThrownBy(() -> cart.changeQuantity(BREAD, 2)).isInstanceOf(CartItemNotFoundException.class);
        }

        @Test
        void refusesAnInvalidQuantity() {
            Cart cart = Cart.empty(CUSTOMER_ID).add(new CartItem(BAKERY, BREAD, 1));

            assertThatThrownBy(() -> cart.changeQuantity(BREAD, 0)).isInstanceOf(InvalidQuantityException.class);
        }
    }

    @Nested
    class Remove {

        @Test
        void removesTheArticle() {
            Cart cart = new Cart(CUSTOMER_ID, List.of(new CartItem(BAKERY, BREAD, 1), new CartItem(BAKERY, CROISSANT, 1)), 7);

            Cart updated = cart.remove(BREAD);

            assertThat(updated.items()).containsExactly(new CartItem(BAKERY, CROISSANT, 1));
            assertThat(updated.version()).isEqualTo(7);
        }

        @Test
        void removingAnAbsentArticleChangesNothing() {
            Cart cart = Cart.empty(CUSTOMER_ID).add(new CartItem(BAKERY, BREAD, 1));

            assertThat(cart.remove(CROISSANT)).isEqualTo(cart);
        }

        @Test
        void afterRemovingTheLastArticleAnotherStoreCanBeAdded() {
            Cart cart = Cart.empty(CUSTOMER_ID).add(new CartItem(BAKERY, BREAD, 1)).remove(BREAD);

            assertThat(cart.add(new CartItem(BUTCHER, CROISSANT, 1)).storeIds()).containsExactly(BUTCHER);
        }
    }
}
