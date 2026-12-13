package com.shoploc.order.application.port.out;

import java.util.UUID;
import com.shoploc.order.domain.Order;

/**
 * Output port: reserves and releases in the store-service the stock of the products of an order.
 * <p>
 * {@link #reserve} is all or nothing for one order: when an article is missing, nothing is reserved.
 * Both calls are idempotent per order id, so calling them again for the same order is safe.
 */
public interface StockReservationPort {

    /**
     * Reserves the stock of every product of the order (services have no stock).
     *
     * @throws com.shoploc.order.domain.exception.InsufficientStockException  some products have too little stock
     *                                                                         (all of them are listed)
     * @throws com.shoploc.order.domain.exception.UnavailableArticlesException store-service does not know
     *                                                                         some articles any more
     * @throws StoreServiceUnavailableException                                store-service cannot answer
     */
    void reserve(Order order);

    /**
     * Gives back the stock reserved for the order. Does nothing when the order has no reservation.
     *
     * @throws StoreServiceUnavailableException store-service cannot answer
     */
    void release(UUID orderId);
}
