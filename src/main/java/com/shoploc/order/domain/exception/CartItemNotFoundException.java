package com.shoploc.order.domain.exception;

import java.util.UUID;

/** The article is not in the cart of the customer. */
public class CartItemNotFoundException extends RuntimeException {

    public CartItemNotFoundException(UUID articleId) {
        super("This article is not in your cart: " + articleId);
    }
}
