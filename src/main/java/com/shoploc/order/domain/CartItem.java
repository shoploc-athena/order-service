package com.shoploc.order.domain;

import java.util.Objects;
import java.util.UUID;

/** One article of the cart, with the store that sells it. */
public record CartItem(UUID storeId, UUID articleId, int quantity) {

    public CartItem {
        Objects.requireNonNull(storeId, "store id is required");
        Objects.requireNonNull(articleId, "article id is required");
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
    }
}
