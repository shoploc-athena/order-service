package com.shoploc.order.application.port.out;

/** The store-service did not answer in time, is down, or returned an unexpected error. */
public class StoreServiceUnavailableException extends RuntimeException {

    public StoreServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
