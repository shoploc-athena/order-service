package com.shoploc.order.domain.exception;

import java.util.List;
import java.util.UUID;

/** The store does not have enough stock for some articles. All of them are listed so the client can fix the cart. */
public class InsufficientStockException extends RuntimeException {

    private final List<UUID> articleIds;

    public InsufficientStockException(List<UUID> articleIds) {
        super("Insufficient stock for articles: " + articleIds);
        this.articleIds = List.copyOf(articleIds);
    }

    public List<UUID> getArticleIds() {
        return articleIds;
    }
}
