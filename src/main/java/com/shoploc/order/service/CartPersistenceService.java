package com.shoploc.order.service;

import java.util.List;
import java.util.UUID;
import com.shoploc.order.entity.CartItem;
import com.shoploc.order.exception.CartModifiedException;
import com.shoploc.order.repository.CartItemRepository;
import com.shoploc.order.repository.CartRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads and writes the cart in the database, with optimistic locking: every write first increments the version
 * of the cart, and only if it is still the version that was read. Otherwise the write is refused with
 * {@link CartModifiedException} and nothing changes.
 * <p>
 * It is a separate bean from {@link CartService} on purpose: {@code @Transactional} only works when the method
 * is called from another bean (Spring proxy). This keeps the calls to store-service outside the transactions.
 */
@Service
public class CartPersistenceService {

    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;

    public CartPersistenceService(CartRepository cartRepository, CartItemRepository cartItemRepository) {
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
    }

    @Transactional(readOnly = true)
    public CartContent read(UUID customerId) {
        return cartRepository.findByCustomerId(customerId)
                .map(cart -> new CartContent(customerId, cart.getVersion(),
                        cartItemRepository.findByCartIdOrderByStoreIdAscArticleIdAsc(cart.getId())))
                .orElseGet(() -> CartContent.empty(customerId));
    }

    /**
     * Replaces the articles of the cart that was read. The cart row is created at the first add.
     *
     * @throws CartModifiedException if the cart changed since {@code read} was read
     */
    @Transactional
    public void replaceItems(CartContent read, List<CartItem> newItems) {
        cartRepository.createIfMissing(UUID.randomUUID(), read.customerId());
        UUID cartId = lockVersion(read);
        cartItemRepository.deleteByCartId(cartId);
        for (CartItem item : newItems) {
            CartItem row = new CartItem(item.getStoreId(), item.getArticleId(), item.getQuantity());
            row.setCartId(cartId);
            cartItemRepository.save(row);
        }
    }

    /**
     * Empties the cart that was ordered. MANDATORY: it runs in the transaction that saves the orders, so the
     * cart is emptied only if the orders are saved, and the orders are saved only if the cart was not changed.
     *
     * @throws CartModifiedException if the cart changed since {@code ordered} was read
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void clear(CartContent ordered) {
        cartItemRepository.deleteByCartId(lockVersion(ordered));
    }

    /** @return the id of the cart, after its version was incremented */
    private UUID lockVersion(CartContent read) {
        if (cartRepository.incrementVersion(read.customerId(), read.version()) == 0) {
            throw new CartModifiedException();
        }
        return cartRepository.findByCustomerId(read.customerId()).orElseThrow().getId();
    }
}
