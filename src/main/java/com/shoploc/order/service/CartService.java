package com.shoploc.order.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.shoploc.order.client.CatalogArticle;
import com.shoploc.order.client.StoreServiceClient;
import com.shoploc.order.dto.AddCartItemRequest;
import com.shoploc.order.dto.CartResponse;
import com.shoploc.order.dto.CartResponse.LineResponse;
import com.shoploc.order.entity.CartItem;
import com.shoploc.order.exception.CartItemNotFoundException;
import com.shoploc.order.exception.InsufficientStockException;
import com.shoploc.order.exception.InvalidQuantityException;
import com.shoploc.order.exception.UnavailableArticlesException;
import org.springframework.stereotype.Service;

/**
 * Reads and changes the cart of the customer. The cart can hold articles of several stores; the order creation
 * makes one order per store. Every method returns the whole cart, with the current names and prices of
 * store-service (the price is never sent by the client).
 * <p>
 * Every change reads the prices BEFORE saving: if store-service fails, the customer gets an error and the cart
 * is not changed, so a retry can never add the quantity twice.
 */
@Service
public class CartService {

    private final CartPersistenceService carts;
    private final StoreServiceClient storeService;

    public CartService(CartPersistenceService carts, StoreServiceClient storeService) {
        this.carts = carts;
        this.storeService = storeService;
    }

    public CartResponse view(UUID customerId) {
        return priced(carts.read(customerId).items());
    }

    /**
     * Adds an article; if it is already in the cart, the quantities are summed. The quantity is checked first
     * (no remote call for a refused quantity), then the article must be published in this store and in stock.
     * Checking the store of the article also means the client cannot attach an article to a store that does
     * not sell it.
     */
    public CartResponse addItem(UUID customerId, AddCartItemRequest request) {
        CartContent cart = carts.read(customerId);
        List<CartItem> items = withAddedItem(cart.items(), request);

        Map<UUID, CatalogArticle> storeArticles = publishedArticles(request.storeId());
        CatalogArticle article = storeArticles.get(request.articleId());
        if (article == null) {
            throw new UnavailableArticlesException(List.of(request.articleId()));
        }
        if (!article.inStock()) {
            throw new InsufficientStockException(List.of(request.articleId()));
        }

        // The articles of this store were just read: only the other stores of the cart are asked
        CartResponse response = priced(items, request.storeId(), storeArticles);
        carts.replaceItems(cart, items);
        return response;
    }

    /** @throws CartItemNotFoundException if the article is not in the cart */
    public CartResponse changeQuantity(UUID customerId, UUID articleId, int quantity) {
        checkQuantity(quantity);
        CartContent cart = carts.read(customerId);
        if (cart.items().stream().noneMatch(item -> item.getArticleId().equals(articleId))) {
            throw new CartItemNotFoundException(articleId);
        }
        List<CartItem> items = cart.items().stream()
                .map(item -> new CartItem(item.getStoreId(), item.getArticleId(),
                        item.getArticleId().equals(articleId) ? quantity : item.getQuantity()))
                .toList();

        CartResponse response = priced(items);
        carts.replaceItems(cart, items);
        return response;
    }

    /** Removing an article that is not in the cart changes nothing (no error). */
    public CartResponse removeItem(UUID customerId, UUID articleId) {
        CartContent cart = carts.read(customerId);
        List<CartItem> items = cart.items().stream()
                .filter(item -> !item.getArticleId().equals(articleId))
                .toList();

        CartResponse response = priced(items);
        carts.replaceItems(cart, items);
        return response;
    }

    /** A new list: the items that were read are never changed, so a refused change leaves nothing behind. */
    private static List<CartItem> withAddedItem(List<CartItem> items, AddCartItemRequest request) {
        checkQuantity(request.quantity());
        List<CartItem> newItems = new ArrayList<>();
        boolean merged = false;
        for (CartItem item : items) {
            if (item.getArticleId().equals(request.articleId())) {
                int sum = item.getQuantity() + request.quantity();
                checkQuantity(sum);
                newItems.add(new CartItem(item.getStoreId(), item.getArticleId(), sum));
                merged = true;
            } else {
                newItems.add(new CartItem(item.getStoreId(), item.getArticleId(), item.getQuantity()));
            }
        }
        if (!merged) {
            newItems.add(new CartItem(request.storeId(), request.articleId(), request.quantity()));
        }
        return newItems;
    }

    private static void checkQuantity(int quantity) {
        if (quantity < 1 || quantity > CartItem.MAX_QUANTITY) {
            throw new InvalidQuantityException(quantity);
        }
    }

    /** Reads the current prices: one store-service call per store of the cart. */
    private CartResponse priced(List<CartItem> items) {
        return priced(items, null, Map.of());
    }

    /** Same, without asking again for the articles of {@code readStoreId}, already read in {@code readArticles}. */
    private CartResponse priced(List<CartItem> items, UUID readStoreId, Map<UUID, CatalogArticle> readArticles) {
        Map<UUID, CatalogArticle> articles = new HashMap<>(readArticles);
        items.stream()
                .map(CartItem::getStoreId)
                .distinct()
                .filter(storeId -> !storeId.equals(readStoreId))
                .forEach(storeId -> articles.putAll(publishedArticles(storeId)));

        List<LineResponse> lines = items.stream()
                .map(item -> line(item, articles.get(item.getArticleId())))
                .toList();
        // Only the available lines count: the ones that can be ordered now
        long total = lines.stream().filter(LineResponse::available).mapToLong(LineResponse::lineTotalCents).sum();
        return new CartResponse(lines, total);
    }

    /** An article that is not published any more has no name and no price, and is not available. */
    private static LineResponse line(CartItem item, CatalogArticle article) {
        if (article == null) {
            return new LineResponse(item.getStoreId(), item.getArticleId(), null, null, item.getQuantity(), null,
                    false);
        }
        return new LineResponse(item.getStoreId(), item.getArticleId(), article.name(), article.priceCents(),
                item.getQuantity(), article.priceCents() * item.getQuantity(), article.inStock());
    }

    private Map<UUID, CatalogArticle> publishedArticles(UUID storeId) {
        return storeService.findPublishedArticles(storeId).stream()
                .collect(Collectors.toMap(CatalogArticle::id, Function.identity()));
    }
}
