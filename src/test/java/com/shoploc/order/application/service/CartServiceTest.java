package com.shoploc.order.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.shoploc.order.application.port.in.AddCartItemCommand;
import com.shoploc.order.application.port.in.CartView;
import com.shoploc.order.application.port.out.CartPort;
import com.shoploc.order.application.port.out.CatalogPort;
import com.shoploc.order.application.port.out.StoreServiceUnavailableException;
import com.shoploc.order.domain.Article;
import com.shoploc.order.domain.Cart;
import com.shoploc.order.domain.CartItem;
import com.shoploc.order.domain.exception.CartItemNotFoundException;
import com.shoploc.order.domain.exception.InsufficientStockException;
import com.shoploc.order.domain.exception.UnavailableArticlesException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class CartServiceTest {

    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID BAKERY = UUID.randomUUID();
    private static final UUID BUTCHER = UUID.randomUUID();
    private static final Article BREAD = new Article(UUID.randomUUID(), "Bread", 250, true, true);
    private static final Article CROISSANT = new Article(UUID.randomUUID(), "Croissant", 120, true, true);
    private static final Article SOLD_OUT_CAKE = new Article(UUID.randomUUID(), "Cake", 900, true, false);

    private final CartPort carts = mock(CartPort.class);
    private final CatalogPort catalog = mock(CatalogPort.class);
    private final CartService service = new CartService(carts, catalog);

    @BeforeEach
    void bakerySellsBreadCroissantAndASoldOutCake() {
        when(catalog.findPublishedArticles(BAKERY)).thenReturn(List.of(BREAD, CROISSANT, SOLD_OUT_CAKE));
    }

    private void storedCart(CartItem... items) {
        when(carts.findByCustomerId(CUSTOMER_ID)).thenReturn(Optional.of(new Cart(CUSTOMER_ID, List.of(items), 5)));
    }

    private static CartItem item(Article article, int quantity) {
        return new CartItem(BAKERY, article.id(), quantity);
    }

    private static AddCartItemCommand add(UUID storeId, Article article, int quantity) {
        return new AddCartItemCommand(CUSTOMER_ID, storeId, article.id(), quantity);
    }

    @Nested
    class View {

        @Test
        void aCustomerWithoutCartGetsAnEmptyCartWithoutCallingTheStoreService() {
            CartView view = service.view(CUSTOMER_ID);

            assertThat(view.lines()).isEmpty();
            assertThat(view.totalCents()).isZero();
            verifyNoInteractions(catalog);
        }

        @Test
        void usesTheCurrentPricesAndCountsOnlyAvailableLines() {
            UUID unpublished = UUID.randomUUID();
            storedCart(item(BREAD, 2), item(SOLD_OUT_CAKE, 1), new CartItem(BAKERY, unpublished, 1));

            CartView view = service.view(CUSTOMER_ID);

            assertThat(view.lines()).containsExactly(
                    new CartView.Line(BAKERY, BREAD.id(), "Bread", 250L, 2, 500L, true),
                    new CartView.Line(BAKERY, SOLD_OUT_CAKE.id(), "Cake", 900L, 1, 900L, false),
                    new CartView.Line(BAKERY, unpublished, null, null, 1, null, false));
            assertThat(view.totalCents()).isEqualTo(500);
            verify(catalog, times(1)).findPublishedArticles(BAKERY);
        }
    }

    @Nested
    class AddItem {

        @Test
        void savesTheCartWithTheNewArticleAndReturnsItPriced() {
            CartView view = service.addItem(add(BAKERY, BREAD, 3));

            verify(carts).save(new Cart(CUSTOMER_ID, List.of(item(BREAD, 3)), 0));
            assertThat(view.totalCents()).isEqualTo(750);
            verify(catalog, times(1)).findPublishedArticles(BAKERY);
        }

        @Test
        void keepsTheVersionThatWasRead() {
            storedCart(item(BREAD, 1));

            service.addItem(add(BAKERY, CROISSANT, 1));

            verify(carts).save(new Cart(CUSTOMER_ID, List.of(item(BREAD, 1), item(CROISSANT, 1)), 5));
        }

        @Test
        void anArticleOfAnotherStoreIsCheckedInThatStoreAndAdded() {
            Article steak = new Article(UUID.randomUUID(), "Steak", 1200, true, true);
            when(catalog.findPublishedArticles(BUTCHER)).thenReturn(List.of(steak));
            storedCart(item(BREAD, 1));

            CartView view = service.addItem(add(BUTCHER, steak, 1));

            verify(carts).save(new Cart(CUSTOMER_ID, List.of(item(BREAD, 1), new CartItem(BUTCHER, steak.id(), 1)), 5));
            // Both stores are priced: the bread stays available next to the steak, each store is read once
            assertThat(view.totalCents()).isEqualTo(250 + 1200);
            assertThat(view.lines()).allMatch(CartView.Line::available);
            verify(catalog, times(1)).findPublishedArticles(BAKERY);
            verify(catalog, times(1)).findPublishedArticles(BUTCHER);
        }

        @Test
        void anArticleNotSoldByThisStoreIsRefused() {
            when(catalog.findPublishedArticles(BUTCHER)).thenReturn(List.of());
            AddCartItemCommand breadAtTheButcher = add(BUTCHER, BREAD, 1);

            assertThatThrownBy(() -> service.addItem(breadAtTheButcher))
                    .isInstanceOfSatisfying(UnavailableArticlesException.class,
                            e -> assertThat(e.getArticleIds()).containsExactly(BREAD.id()));
            verify(carts, never()).save(any());
        }

        @Test
        void anArticleOutOfStockIsRefused() {
            AddCartItemCommand cake = add(BAKERY, SOLD_OUT_CAKE, 1);

            assertThatThrownBy(() -> service.addItem(cake)).isInstanceOf(InsufficientStockException.class);
            verify(carts, never()).save(any());
        }

        @Test
        void nothingIsSavedWhenTheStoreServiceIsDown() {
            when(catalog.findPublishedArticles(BAKERY)).thenThrow(new StoreServiceUnavailableException("down", null));
            AddCartItemCommand bread = add(BAKERY, BREAD, 1);

            assertThatThrownBy(() -> service.addItem(bread)).isInstanceOf(StoreServiceUnavailableException.class);
            verify(carts, never()).save(any());
        }

        /** Review of PR #8: an error must leave the cart unchanged, or a retry adds the quantity twice. */
        @Test
        void nothingIsSavedWhenAnotherStoreOfTheCartCannotBePriced() {
            Article steak = new Article(UUID.randomUUID(), "Steak", 1200, true, true);
            when(catalog.findPublishedArticles(BUTCHER)).thenReturn(List.of(steak));
            when(catalog.findPublishedArticles(BAKERY)).thenThrow(new StoreServiceUnavailableException("down", null));
            storedCart(item(BREAD, 1));
            AddCartItemCommand addSteak = add(BUTCHER, steak, 1);

            assertThatThrownBy(() -> service.addItem(addSteak)).isInstanceOf(StoreServiceUnavailableException.class);
            verify(carts, never()).save(any());
        }
    }

    @Nested
    class ChangeAndRemove {

        @Test
        void changesTheQuantity() {
            storedCart(item(BREAD, 1));

            CartView view = service.changeQuantity(CUSTOMER_ID, BREAD.id(), 4);

            verify(carts).save(new Cart(CUSTOMER_ID, List.of(item(BREAD, 4)), 5));
            assertThat(view.totalCents()).isEqualTo(1000);
        }

        @Test
        void changingAnAbsentArticleIsRefused() {
            UUID croissantId = CROISSANT.id();

            assertThatThrownBy(() -> service.changeQuantity(CUSTOMER_ID, croissantId, 2))
                    .isInstanceOf(CartItemNotFoundException.class);
            verify(carts, never()).save(any());
        }

        @Test
        void aQuantityIsNotChangedWhenTheCartCannotBePriced() {
            storedCart(item(BREAD, 1));
            when(catalog.findPublishedArticles(BAKERY)).thenThrow(new StoreServiceUnavailableException("down", null));
            UUID breadId = BREAD.id();

            assertThatThrownBy(() -> service.changeQuantity(CUSTOMER_ID, breadId, 4))
                    .isInstanceOf(StoreServiceUnavailableException.class);
            verify(carts, never()).save(any());
        }

        @Test
        void anArticleIsNotRemovedWhenTheCartCannotBePriced() {
            storedCart(item(BREAD, 1), item(CROISSANT, 2));
            when(catalog.findPublishedArticles(BAKERY)).thenThrow(new StoreServiceUnavailableException("down", null));
            UUID breadId = BREAD.id();

            assertThatThrownBy(() -> service.removeItem(CUSTOMER_ID, breadId))
                    .isInstanceOf(StoreServiceUnavailableException.class);
            verify(carts, never()).save(any());
        }

        @Test
        void removesTheArticle() {
            storedCart(item(BREAD, 1), item(CROISSANT, 2));

            CartView view = service.removeItem(CUSTOMER_ID, BREAD.id());

            verify(carts).save(new Cart(CUSTOMER_ID, List.of(item(CROISSANT, 2)), 5));
            assertThat(view.totalCents()).isEqualTo(240);
        }
    }
}
