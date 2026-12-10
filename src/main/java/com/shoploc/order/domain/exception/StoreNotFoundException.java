package com.shoploc.order.domain.exception;

import java.util.UUID;

/** The store of the cart does not exist or is not active any more. */
public class StoreNotFoundException extends RuntimeException {

    public StoreNotFoundException(UUID storeId) {
        super("Store not found or not active: " + storeId);
    }
}
