package com.shoploc.order.exception;

/** A pickup slot is missing, duplicated, given for a store that is not in the cart, in the past or reversed. */
public class InvalidPickupSlotException extends RuntimeException {

    public InvalidPickupSlotException(String message) {
        super(message);
    }
}
