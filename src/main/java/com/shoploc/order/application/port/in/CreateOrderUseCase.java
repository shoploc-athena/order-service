package com.shoploc.order.application.port.in;

import com.shoploc.order.domain.Checkout;

/** Input port: turns the cart of the customer into one order per store (UC-CLI-09). */
public interface CreateOrderUseCase {

    Checkout createOrder(CreateOrderCommand command);
}
