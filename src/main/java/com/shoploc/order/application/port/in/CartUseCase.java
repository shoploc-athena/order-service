package com.shoploc.order.application.port.in;

import java.util.UUID;

/** Input port: the customer reads and fills their cart. Every method returns the cart after the change. */
public interface CartUseCase {

    CartView view(UUID customerId);

    CartView addItem(AddCartItemCommand command);

    CartView changeQuantity(UUID customerId, UUID articleId, int quantity);

    CartView removeItem(UUID customerId, UUID articleId);
}
