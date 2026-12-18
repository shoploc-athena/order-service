package com.shoploc.order.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;
import com.shoploc.order.client.CatalogArticle;
import com.shoploc.order.client.StoreServiceClient;
import com.shoploc.order.dto.AddCartItemRequest;
import com.shoploc.order.dto.CartResponse;
import com.shoploc.order.dto.CartResponse.LineResponse;
import com.shoploc.order.entity.CartItem;
import com.shoploc.order.exception.CartItemNotFoundException;
import com.shoploc.order.exception.InsufficientStockException;
import com.shoploc.order.exception.InvalidQuantityException;
import com.shoploc.order.exception.StoreServiceUnavailableException;
import com.shoploc.order.exception.UnavailableArticlesException;
import org.assertj.core.api.ListAssert;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CartServiceTest {

    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID BAKERY = UUID.randomUUID();
    private static final UUID BUTCHER = UUID.randomUUID();
    private static final CatalogArticle BREAD = new CatalogArticle(UUID.randomUUID(), "Bread", 250, true, true);
    private static final CatalogArticle CROISSANT = new CatalogArticle(UUID.randomUUID(), "Croissant", 120, true, true);
    private static final CatalogArticle SOLD_OUT_CAKE = new CatalogArticle(UUID.randomUUID(), "Cake", 900, true, false);
    private static final CatalogArticle STEAK = new CatalogArticle(UUID.randomUUID(), "Steak", 1200, true, true);

    private final CartPersistenceService carts = mock(CartPersistenceService.class);
    private final StoreServiceClient storeService = mock(StoreServiceClient.class);
    private final CartService service = new CartService(carts, storeService);

    /** The cart that was read: a change must be saved against this exact read (its version). */
    private CartContent stored = CartContent.empty(CUSTOMER_ID);

    @BeforeEach
    void catalogue() {
        when(storeService.findPublishedArticles(BAKERY)).thenReturn(List.of(BREAD, CROISSANT, SOLD_OUT_CAKE));
        when(storeService.findPublishedArticles(BUTCHER)).thenReturn(List.of(STEAK));
        when(carts.read(CUSTOMER_ID)).thenAnswer(invocation -> stored);
    }

    private void storedCart(CartItem... items) {
        stored = new CartContent(CUSTOMER_ID, 5, List.of(items));
    }

    private static CartItem item(CatalogArticle article, int quantity) {
        return new CartItem(BAKERY, article.id(), quantity);
    }

    private static AddCartItemRequest add(UUID storeId, CatalogArticle article, int quantity) {
        return new AddCartItemRequest(storeId, article.id(), quantity);
    }

    /** The items saved for the cart that was read, as (store, article, quantity). */
    private ListAssert<Tuple> savedItems() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<CartItem>> items = ArgumentCaptor.forClass(List.class);
        verify(carts).replaceItems(eq(stored), items.capture());
        return assertThat(items.getValue().stream()
                .map(i -> tuple(i.getStoreId(), i.getArticleId(), i.getQuantity())).toList());
    }

    private void assertNothingSaved() {
        verify(carts, never()).replaceItems(any(), any());
    }

    @Nested
    class View {

        @Test
        void aCustomerWithoutCartGetsAnEmptyCartWithoutCallingTheStoreService() {
            CartResponse view = service.view(CUSTOMER_ID);

            assertThat(view.items()).isEmpty();
            assertThat(view.totalCents()).isZero();
            verifyNoInteractions(storeService);
        }

        @Test
        void usesTheCurrentPricesAndCountsOnlyAvailableLines() {
            UUID unpublished = UUID.randomUUID();
            storedCart(item(BREAD, 2), item(SOLD_OUT_CAKE, 1), new CartItem(BAKERY, unpublished, 1));

            CartResponse view = service.view(CUSTOMER_ID);

            assertThat(view.items()).containsExactly(
                    new LineResponse(BAKERY, BREAD.id(), "Bread", 250L, 2, 500L, true),
                    new LineResponse(BAKERY, SOLD_OUT_CAKE.id(), "Cake", 900L, 1, 900L, false),
                    new LineResponse(BAKERY, unpublished, null, null, 1, null, false));
            assertThat(view.totalCents()).isEqualTo(500);
            verify(storeService, times(1)).findPublishedArticles(BAKERY);
        }
    }

    @Nested
    class AddItem {

        @Test
        void savesTheCartWithTheNewArticleAndReturnsItPriced() {
            CartResponse view = service.addItem(CUSTOMER_ID, add(BAKERY, BREAD, 3));

            savedItems().containsExactly(tuple(BAKERY, BREAD.id(), 3));
            assertThat(view.totalCents()).isEqualTo(750);
            verify(storeService, times(1)).findPublishedArticles(BAKERY);
        }

        @Test
        void keepsTheArticlesAlreadyInTheCart() {
            storedCart(item(BREAD, 1));

            service.addItem(CUSTOMER_ID, add(BAKERY, CROISSANT, 1));

            savedItems().containsExactly(tuple(BAKERY, BREAD.id(), 1), tuple(BAKERY, CROISSANT.id(), 1));
        }

        @Test
        void sumsTheQuantitiesOfTheSameArticle() {
            storedCart(item(BREAD, 2));

            CartResponse view = service.addItem(CUSTOMER_ID, add(BAKERY, BREAD, 3));

            savedItems().containsExactly(tuple(BAKERY, BREAD.id(), 5));
            assertThat(view.totalCents()).isEqualTo(1250);
        }

        @Test
        void refusesASumAboveTheMaximumWithoutCallingTheStoreService() {
            storedCart(item(BREAD, 98));
            AddCartItemRequest two = add(BAKERY, BREAD, 2);

            assertThatThrownBy(() -> service.addItem(CUSTOMER_ID, two)).isInstanceOf(InvalidQuantityException.class);
            verifyNoInteractions(storeService);
            assertNothingSaved();
        }

        @Test
        void refusesAQuantityOutOfRange() {
            AddCartItemRequest zero = add(BAKERY, BREAD, 0);
            AddCartItemRequest hundred = add(BAKERY, BREAD, 100);

            assertThatThrownBy(() -> service.addItem(CUSTOMER_ID, zero)).isInstanceOf(InvalidQuantityException.class);
            assertThatThrownBy(() -> service.addItem(CUSTOMER_ID, hundred))
                    .isInstanceOf(InvalidQuantityException.class);
            assertNothingSaved();
        }

        @Test
        void aRefusedAddLeavesTheReadItemsUnchanged() {
            storedCart(item(BREAD, 98));
            AddCartItemRequest two = add(BAKERY, BREAD, 2);

            assertThatThrownBy(() -> service.addItem(CUSTOMER_ID, two)).isInstanceOf(InvalidQuantityException.class);

            assertThat(stored.items().getFirst().getQuantity()).isEqualTo(98);
        }

        @Test
        void anArticleOfAnotherStoreIsCheckedInThatStoreAndAdded() {
            storedCart(item(BREAD, 1));

            CartResponse view = service.addItem(CUSTOMER_ID, add(BUTCHER, STEAK, 1));

            savedItems().containsExactly(tuple(BAKERY, BREAD.id(), 1), tuple(BUTCHER, STEAK.id(), 1));
            // Both stores are priced: the bread stays available next to the steak, each store is read once
            assertThat(view.totalCents()).isEqualTo(250 + 1200);
            assertThat(view.items()).allMatch(LineResponse::available);
            verify(storeService, times(1)).findPublishedArticles(BAKERY);
            verify(storeService, times(1)).findPublishedArticles(BUTCHER);
        }

        @Test
        void anArticleNotSoldByThisStoreIsRefused() {
            AddCartItemRequest breadAtTheButcher = add(BUTCHER, BREAD, 1);

            assertThatThrownBy(() -> service.addItem(CUSTOMER_ID, breadAtTheButcher))
                    .isInstanceOfSatisfying(UnavailableArticlesException.class,
                            e -> assertThat(e.getArticleIds()).containsExactly(BREAD.id()));
            assertNothingSaved();
        }

        @Test
        void anArticleOutOfStockIsRefused() {
            AddCartItemRequest cake = add(BAKERY, SOLD_OUT_CAKE, 1);

            assertThatThrownBy(() -> service.addItem(CUSTOMER_ID, cake)).isInstanceOf(InsufficientStockException.class);
            assertNothingSaved();
        }

        @Test
        void nothingIsSavedWhenTheStoreServiceIsDown() {
            when(storeService.findPublishedArticles(BAKERY))
                    .thenThrow(new StoreServiceUnavailableException("down", null));
            AddCartItemRequest bread = add(BAKERY, BREAD, 1);

            assertThatThrownBy(() -> service.addItem(CUSTOMER_ID, bread))
                    .isInstanceOf(StoreServiceUnavailableException.class);
            assertNothingSaved();
        }

        /** Review of PR #8: an error must leave the cart unchanged, or a retry adds the quantity twice. */
        @Test
        void nothingIsSavedWhenAnotherStoreOfTheCartCannotBePriced() {
            when(storeService.findPublishedArticles(BAKERY))
                    .thenThrow(new StoreServiceUnavailableException("down", null));
            storedCart(item(BREAD, 1));
            AddCartItemRequest addSteak = add(BUTCHER, STEAK, 1);

            assertThatThrownBy(() -> service.addItem(CUSTOMER_ID, addSteak))
                    .isInstanceOf(StoreServiceUnavailableException.class);
            assertNothingSaved();
        }
    }

    @Nested
    class ChangeAndRemove {

        @Test
        void changesTheQuantity() {
            storedCart(item(BREAD, 1), item(CROISSANT, 1));

            CartResponse view = service.changeQuantity(CUSTOMER_ID, BREAD.id(), 4);

            savedItems().containsExactly(tuple(BAKERY, BREAD.id(), 4), tuple(BAKERY, CROISSANT.id(), 1));
            assertThat(view.totalCents()).isEqualTo(1000 + 120);
        }

        @Test
        void refusesAnInvalidQuantityBeforeReadingTheCart() {
            UUID breadId = BREAD.id();

            assertThatThrownBy(() -> service.changeQuantity(CUSTOMER_ID, breadId, 0))
                    .isInstanceOf(InvalidQuantityException.class);
            verifyNoInteractions(carts, storeService);
        }

        @Test
        void changingAnAbsentArticleIsRefused() {
            UUID croissantId = CROISSANT.id();

            assertThatThrownBy(() -> service.changeQuantity(CUSTOMER_ID, croissantId, 2))
                    .isInstanceOf(CartItemNotFoundException.class);
            assertNothingSaved();
        }

        @Test
        void aQuantityIsNotChangedWhenTheCartCannotBePriced() {
            storedCart(item(BREAD, 1));
            when(storeService.findPublishedArticles(BAKERY))
                    .thenThrow(new StoreServiceUnavailableException("down", null));
            UUID breadId = BREAD.id();

            assertThatThrownBy(() -> service.changeQuantity(CUSTOMER_ID, breadId, 4))
                    .isInstanceOf(StoreServiceUnavailableException.class);
            assertNothingSaved();
        }

        @Test
        void removesTheArticle() {
            storedCart(item(BREAD, 1), item(CROISSANT, 2));

            CartResponse view = service.removeItem(CUSTOMER_ID, BREAD.id());

            savedItems().containsExactly(tuple(BAKERY, CROISSANT.id(), 2));
            assertThat(view.totalCents()).isEqualTo(240);
        }

        @Test
        void removingAnAbsentArticleKeepsTheOtherArticles() {
            storedCart(item(BREAD, 1));

            service.removeItem(CUSTOMER_ID, CROISSANT.id());

            savedItems().containsExactly(tuple(BAKERY, BREAD.id(), 1));
        }

        @Test
        void anArticleIsNotRemovedWhenTheCartCannotBePriced() {
            storedCart(item(BREAD, 1), item(CROISSANT, 2));
            when(storeService.findPublishedArticles(BAKERY))
                    .thenThrow(new StoreServiceUnavailableException("down", null));
            UUID breadId = BREAD.id();

            assertThatThrownBy(() -> service.removeItem(CUSTOMER_ID, breadId))
                    .isInstanceOf(StoreServiceUnavailableException.class);
            assertNothingSaved();
        }

        @Test
        void afterRemovingTheLastArticleTheCartIsEmptyAndFree() {
            storedCart(item(BREAD, 1));

            CartResponse view = service.removeItem(CUSTOMER_ID, BREAD.id());

            savedItems().isEmpty();
            assertThat(view.totalCents()).isZero();
        }
    }
}
