package com.shoploc.order.service;

import com.shoploc.order.entity.Checkout;
import com.shoploc.order.exception.CartModifiedException;
import com.shoploc.order.repository.CheckoutRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Saves the orders and empties the cart in ONE transaction: either both happen, or neither.
 * <p>
 * It is a separate bean from {@link OrderService} on purpose: {@code @Transactional} only works when the method
 * is called from another bean (Spring proxy). The calls to store-service of OrderService (catalogue, stock)
 * therefore stay outside the transaction, and no database connection is held while waiting for them.
 */
@Service
public class OrderPersistenceService {

    private final CheckoutRepository checkoutRepository;
    private final CartPersistenceService carts;

    public OrderPersistenceService(CheckoutRepository checkoutRepository, CartPersistenceService carts) {
        this.checkoutRepository = checkoutRepository;
        this.carts = carts;
    }

    /**
     * @throws CartModifiedException if the cart changed since it was read: nothing is saved
     *                               (an article added meanwhile is never deleted without being ordered)
     */
    @Transactional
    public void saveOrdersAndClearCart(Checkout checkout, CartContent orderedCart) {
        checkoutRepository.save(checkout);
        carts.clear(orderedCart);
    }
}
