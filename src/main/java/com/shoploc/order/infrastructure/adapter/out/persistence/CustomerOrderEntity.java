package com.shoploc.order.infrastructure.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;
import com.shoploc.order.domain.Order;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Row of customer_order. Statuses are stored as text, exactly like the CHECK constraints of V1.
 * Columns used by later tickets (payment_reference, expires_at, collected_at, pickup_delay_min) are not mapped
 * and stay NULL; currency keeps its database default (EUR).
 */
@Entity
@Table(name = "customer_order")
class CustomerOrderEntity {

    @Id
    private UUID id;

    @Column(name = "checkout_id", nullable = false)
    private UUID checkoutId;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "customer_display_name", nullable = false)
    private String customerDisplayName;

    @Column(name = "store_id", nullable = false)
    private UUID storeId;

    @Column(name = "store_name", nullable = false)
    private String storeName;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "pickup_code", nullable = false, length = 6)
    private String pickupCode;

    @Column(name = "pickup_slot_start", nullable = false)
    private Instant pickupSlotStart;

    @Column(name = "pickup_slot_end", nullable = false)
    private Instant pickupSlotEnd;

    @Column(name = "total_amount", nullable = false)
    private long totalAmount;

    @Column(name = "payment_mode", nullable = false, length = 20)
    private String paymentMode;

    @Column(name = "payment_status", nullable = false, length = 20)
    private String paymentStatus;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Optimistic locking: the state machine (GLOP-90) will rely on it to detect concurrent updates. */
    @Version
    private long version;

    protected CustomerOrderEntity() {
        // required by JPA
    }

    CustomerOrderEntity(Order order) {
        this.id = order.id();
        this.checkoutId = order.checkoutId();
        this.customerId = order.customer().id();
        this.customerDisplayName = order.customer().displayName();
        this.storeId = order.store().id();
        this.storeName = order.store().name();
        this.status = order.status().name();
        this.pickupCode = order.pickupCode();
        this.pickupSlotStart = order.pickupSlot().start();
        this.pickupSlotEnd = order.pickupSlot().end();
        this.totalAmount = order.totalCents();
        this.paymentMode = order.paymentMode().name();
        this.paymentStatus = order.paymentStatus().name();
        this.createdAt = order.createdAt();
        this.updatedAt = order.createdAt();
    }
}
