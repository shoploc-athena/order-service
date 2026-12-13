package com.shoploc.order.application.port.out;

import java.util.Optional;
import java.util.UUID;
import com.shoploc.order.domain.Cart;

/**
 * Output port: reads and writes the cart of a customer.
 * <p>
 * Writes use optimistic locking: they only succeed if the stored version is still {@link Cart#version()},
 * otherwise they throw {@link com.shoploc.order.domain.exception.CartModifiedException} and change nothing.
 */
public interface CartPort {

    Optional<Cart> findByCustomerId(UUID customerId);

    /** Replaces the stored articles with the ones of the cart (creates the cart on the first save). */
    void save(Cart cart);

    /**
     * Removes every article of the cart, only if it was not changed since it was read.
     * Called in the same transaction as the order save, so a refused clear also cancels the orders.
     */
    void clear(Cart cart);
}
