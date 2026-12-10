package com.shoploc.order.application.port.out;

import java.util.Optional;
import java.util.UUID;
import com.shoploc.order.domain.Cart;

/** Output port: reads and empties the cart of a customer. */
public interface CartPort {

    Optional<Cart> findByCustomerId(UUID customerId);

    /** Removes every article of the cart. Called in the same transaction as the order save. */
    void clear(UUID customerId);
}
