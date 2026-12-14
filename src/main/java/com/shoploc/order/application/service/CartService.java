package com.shoploc.order.application.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.shoploc.order.application.port.in.AddCartItemCommand;
import com.shoploc.order.application.port.in.CartUseCase;
import com.shoploc.order.application.port.in.CartView;
import com.shoploc.order.application.port.out.CartPort;
import com.shoploc.order.application.port.out.CatalogPort;
import com.shoploc.order.domain.Article;
import com.shoploc.order.domain.Cart;
import com.shoploc.order.domain.CartItem;
import com.shoploc.order.domain.exception.InsufficientStockException;
import com.shoploc.order.domain.exception.UnavailableArticlesException;

/**
 * Reads and changes the cart of the customer. The business rules (quantities) are in {@link Cart};
 * this class loads the cart, checks the article in the store-service, and saves the result.
 * Every change reads the prices BEFORE saving: an error from store-service leaves the cart unchanged.
 * <p>
 * This class has no Spring annotation: it is declared as a bean in the infrastructure (UseCaseConfig).
 */
public class CartService implements CartUseCase {

    private final CartPort carts;
    private final CatalogPort catalog;

    public CartService(CartPort carts, CatalogPort catalog) {
        this.carts = carts;
        this.catalog = catalog;
    }

    @Override
    public CartView view(UUID customerId) {
        return priced(currentCart(customerId));
    }

    /**
     * The domain rules are checked first (no remote call for a refused article), then the article must be
     * published in this store and in stock. Checking the store of the article also means the client cannot
     * attach an article to a store that does not sell it.
     */
    @Override
    public CartView addItem(AddCartItemCommand command) {
        Cart updated = currentCart(command.customerId())
                .add(new CartItem(command.storeId(), command.articleId(), command.quantity()));

        Map<UUID, Article> storeArticles = publishedArticles(command.storeId());
        Article article = storeArticles.get(command.articleId());
        if (article == null) {
            throw new UnavailableArticlesException(List.of(command.articleId()));
        }
        if (!article.inStock()) {
            throw new InsufficientStockException(List.of(command.articleId()));
        }

        // Prices first (the articles of this store were just read: only the other stores are asked),
        // then the save: if store-service fails, the cart is not changed and a retry cannot add twice
        CartView view = priced(updated, command.storeId(), storeArticles);
        carts.save(updated);
        return view;
    }

    @Override
    public CartView changeQuantity(UUID customerId, UUID articleId, int quantity) {
        Cart updated = currentCart(customerId).changeQuantity(articleId, quantity);
        CartView view = priced(updated);
        carts.save(updated);
        return view;
    }

    @Override
    public CartView removeItem(UUID customerId, UUID articleId) {
        Cart updated = currentCart(customerId).remove(articleId);
        CartView view = priced(updated);
        carts.save(updated);
        return view;
    }

    private Cart currentCart(UUID customerId) {
        return carts.findByCustomerId(customerId).orElseGet(() -> Cart.empty(customerId));
    }

    /** Reads the current prices: one store-service call per store of the cart. */
    private CartView priced(Cart cart) {
        return priced(cart, null, Map.of());
    }

    /** Same, without asking again for the articles of {@code readStoreId}, already read in {@code readArticles}. */
    private CartView priced(Cart cart, UUID readStoreId, Map<UUID, Article> readArticles) {
        Map<UUID, Article> articles = new HashMap<>(readArticles);
        cart.storeIds().stream()
                .filter(storeId -> !storeId.equals(readStoreId))
                .forEach(storeId -> articles.putAll(publishedArticles(storeId)));
        return CartView.of(cart, articles);
    }

    private Map<UUID, Article> publishedArticles(UUID storeId) {
        return catalog.findPublishedArticles(storeId).stream()
                .collect(Collectors.toMap(Article::id, Function.identity()));
    }
}
