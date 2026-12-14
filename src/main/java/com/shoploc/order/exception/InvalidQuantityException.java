package com.shoploc.order.exception;

import com.shoploc.order.entity.CartItem;

/** The quantity of an article in the cart must be between 1 and {@link CartItem#MAX_QUANTITY}. */
public class InvalidQuantityException extends RuntimeException {

    public InvalidQuantityException(int quantity) {
        super("The quantity must be between 1 and " + CartItem.MAX_QUANTITY + " (was " + quantity + ")");
    }
}
