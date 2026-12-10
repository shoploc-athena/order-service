package com.shoploc.order.application.port.out;

import com.shoploc.order.domain.Checkout;

/** Output port: saves a checkout with all its orders, lines and first history entry. */
public interface OrderRepository {

    void save(Checkout checkout);
}
