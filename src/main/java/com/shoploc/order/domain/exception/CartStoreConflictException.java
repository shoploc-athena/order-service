package com.shoploc.order.domain.exception;

import java.util.UUID;

/** MVP rule: a cart holds the articles of one store only. */
public class CartStoreConflictException extends RuntimeException {

    private final UUID cartStoreId;

    public CartStoreConflictException(UUID cartStoreId) {
        super("Your cart already contains articles from another store. "
                + "Order them or remove them before adding articles from this store.");
        this.cartStoreId = cartStoreId;
    }

    public UUID getCartStoreId() {
        return cartStoreId;
    }
}
