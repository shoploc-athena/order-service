package com.shoploc.order.application.port.out;

import com.shoploc.order.domain.Order;

/**
 * Output port: reserves in the store-service the stock of the products of an order.
 * The call is idempotent per order id, so calling it again for the same order is safe.
 * Implementations throw {@link com.shoploc.order.domain.exception.InsufficientStockException} when the stock
 * is too low, and {@link StoreServiceUnavailableException} when the store-service cannot answer.
 */
public interface StockReservationPort {

    void reserve(Order order);
}
