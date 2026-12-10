package com.shoploc.order.infrastructure.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Row of order_checkout. idempotency_key is not mapped yet (GLOP-108) and stays NULL. */
@Entity
@Table(name = "order_checkout")
class CheckoutEntity {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "request_hash", nullable = false)
    private String requestHash;

    @Column(name = "total_amount", nullable = false)
    private long totalAmount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected CheckoutEntity() {
        // required by JPA
    }

    CheckoutEntity(UUID id, UUID customerId, String requestHash, long totalAmount, Instant createdAt) {
        this.id = id;
        this.customerId = customerId;
        this.requestHash = requestHash;
        this.totalAmount = totalAmount;
        this.createdAt = createdAt;
    }
}
