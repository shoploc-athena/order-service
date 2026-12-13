package com.shoploc.order.domain.exception;

/**
 * The cart was changed by another request since it was read (another tab, a double click, or an article
 * added while the order was being created). Nothing was saved: the client reads the cart again and retries.
 */
public class CartModifiedException extends RuntimeException {

    public CartModifiedException() {
        super("Your cart was changed in the meantime. Please check it and try again.");
    }
}
