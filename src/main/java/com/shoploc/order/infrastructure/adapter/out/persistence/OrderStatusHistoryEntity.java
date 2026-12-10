package com.shoploc.order.infrastructure.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Row of order_status_history. For the creation entry, from_status is not mapped and stays NULL. */
@Entity
@Table(name = "order_status_history")
class OrderStatusHistoryEntity {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "to_status", nullable = false, length = 20)
    private String toStatus;

    @Column(name = "actor_id")
    private UUID actorId;

    @Column(name = "actor_role", nullable = false, length = 50)
    private String actorRole;

    @Column(name = "changed_at", nullable = false)
    private Instant changedAt;

    protected OrderStatusHistoryEntity() {
        // required by JPA
    }

    OrderStatusHistoryEntity(UUID orderId, String toStatus, UUID actorId, String actorRole, Instant changedAt) {
        this.id = UUID.randomUUID();
        this.orderId = orderId;
        this.toStatus = toStatus;
        this.actorId = actorId;
        this.actorRole = actorRole;
        this.changedAt = changedAt;
    }
}
