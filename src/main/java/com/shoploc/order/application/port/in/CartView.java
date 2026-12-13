package com.shoploc.order.application.port.in;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.shoploc.order.domain.Article;
import com.shoploc.order.domain.Cart;
import com.shoploc.order.domain.CartItem;

/**
 * The cart as shown to the customer, with the current names and prices of the store-service.
 * The total only counts the available lines: the ones that can be ordered now.
 */
public record CartView(List<Line> lines, long totalCents) {

    public CartView {
        lines = List.copyOf(lines);
    }

    /**
     * @param name           null when the article is not published any more
     * @param unitPriceCents null when the article is not published any more
     * @param available      false when the article is not published any more or out of stock
     */
    public record Line(UUID storeId, UUID articleId, String name, Long unitPriceCents, int quantity,
                       Long lineTotalCents, boolean available) {
    }

    /** @param publishedArticles the published articles of the stores of the cart, by id */
    public static CartView of(Cart cart, Map<UUID, Article> publishedArticles) {
        List<Line> lines = cart.items().stream()
                .map(item -> line(item, publishedArticles.get(item.articleId())))
                .toList();
        long total = lines.stream()
                .filter(Line::available)
                .mapToLong(Line::lineTotalCents)
                .sum();
        return new CartView(lines, total);
    }

    private static Line line(CartItem item, Article article) {
        if (article == null) {
            return new Line(item.storeId(), item.articleId(), null, null, item.quantity(), null, false);
        }
        return new Line(item.storeId(), item.articleId(), article.name(), article.priceCents(), item.quantity(),
                article.priceCents() * item.quantity(), article.inStock());
    }
}
