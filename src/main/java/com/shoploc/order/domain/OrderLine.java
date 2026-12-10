package com.shoploc.order.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * One article of an order. The label and the unit price are copied from the catalogue
 * at order time, so later price changes do not modify the order.
 *
 * @param stockManaged true when the stock of this article must be reserved (products, not services)
 */
public record OrderLine(UUID articleId, String label, long unitPriceCents, int quantity, boolean stockManaged) {

    public OrderLine {
        Objects.requireNonNull(articleId, "article id is required");
        Objects.requireNonNull(label, "label is required");
        if (unitPriceCents < 0) {
            throw new IllegalArgumentException("unit price must not be negative");
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
    }

    /** Builds the line from the catalogue article and the quantity of the cart. */
    public static OrderLine of(Article article, int quantity) {
        return new OrderLine(article.id(), article.name(), article.priceCents(), quantity, article.stockManaged());
    }

    public long lineTotalCents() {
        return Math.multiplyExact(unitPriceCents, quantity);
    }
}
