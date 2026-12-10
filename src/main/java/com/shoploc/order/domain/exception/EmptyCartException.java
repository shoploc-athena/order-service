package com.shoploc.order.domain.exception;

/** The customer has no cart or an empty cart: there is nothing to order. */
public class EmptyCartException extends RuntimeException {

    public EmptyCartException() {
        super("The cart is empty");
    }
}
