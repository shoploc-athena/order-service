package com.shoploc.order.domain;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A click and collect order for one store. A cart with articles from two stores gives two orders,
 * linked by the same checkout.
 * <p>
 * The id is generated when the order is created, before the stock reservation, so the store-service
 * can recognise a repeated reservation call for the same order (idempotency).
 */
public record Order(
        UUID id,
        UUID checkoutId,
        Customer customer,
        Store store,
        PickupSlot pickupSlot,
        List<OrderLine> lines,
        PaymentMode paymentMode,
        OrderStatus status,
        PaymentStatus paymentStatus,
        String pickupCode,
        Instant createdAt) {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int PICKUP_CODE_BOUND = 1_000_000;

    public Order {
        Objects.requireNonNull(id, "id is required");
        Objects.requireNonNull(checkoutId, "checkout id is required");
        Objects.requireNonNull(customer, "customer is required");
        Objects.requireNonNull(store, "store is required");
        Objects.requireNonNull(pickupSlot, "pickup slot is required");
        Objects.requireNonNull(paymentMode, "payment mode is required");
        Objects.requireNonNull(status, "status is required");
        Objects.requireNonNull(paymentStatus, "payment status is required");
        Objects.requireNonNull(pickupCode, "pickup code is required");
        Objects.requireNonNull(createdAt, "creation date is required");
        lines = List.copyOf(lines);
        if (lines.isEmpty()) {
            throw new IllegalArgumentException("an order needs at least one line");
        }
    }

    /**
     * Creates a new order: status CONFIRMED, payment TO_PAY (paid at the store), and a random pickup code.
     */
    public static Order create(UUID checkoutId, Customer customer, Store store, PickupSlot pickupSlot,
                               List<OrderLine> lines, PaymentMode paymentMode, Instant createdAt) {
        return new Order(UUID.randomUUID(), checkoutId, customer, store, pickupSlot, lines, paymentMode,
                OrderStatus.CONFIRMED, PaymentStatus.TO_PAY, newPickupCode(), createdAt);
    }

    /** Total computed by the server from the catalogue prices. */
    public long totalCents() {
        return lines.stream().mapToLong(OrderLine::lineTotalCents).reduce(0L, Math::addExact);
    }

    /** Six digits that the customer shows at the store, for example "042917". */
    private static String newPickupCode() {
        return String.format("%06d", RANDOM.nextInt(PICKUP_CODE_BOUND));
    }
}
