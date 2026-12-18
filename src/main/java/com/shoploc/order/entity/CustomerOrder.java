package com.shoploc.order.entity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * A click and collect order for one store (table customer_order). A cart with articles from two stores
 * gives two orders, linked by the same {@link Checkout}.
 * <p>
 * The id is set by the service when the order is built, BEFORE the stock reservation: store-service uses it
 * to recognise a repeated reservation call for the same order (idempotency).
 * Columns used by later tickets (payment_reference, expires_at, collected_at, pickup_delay_min) are not mapped
 * and stay NULL; currency keeps its database default (EUR).
 */
@Entity
@Table(name = "customer_order")
public class CustomerOrder {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "checkout_id", nullable = false)
    private Checkout checkout;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "customer_display_name", nullable = false)
    private String customerDisplayName;

    @Column(name = "store_id", nullable = false)
    private UUID storeId;

    /** Copied from store-service at order time, so a later change of the store name does not change the order. */
    @Column(name = "store_name", nullable = false)
    private String storeName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @Column(name = "pickup_code", nullable = false, length = 6)
    private String pickupCode;

    @Column(name = "pickup_slot_start", nullable = false)
    private Instant pickupSlotStart;

    @Column(name = "pickup_slot_end", nullable = false)
    private Instant pickupSlotEnd;

    @Column(name = "total_amount", nullable = false)
    private long totalAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_mode", nullable = false, length = 20)
    private PaymentMode paymentMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 20)
    private PaymentStatus paymentStatus;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Optimistic locking: the state machine (GLOP-90) will rely on it to detect concurrent updates. */
    @Version
    private long version;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL)
    private List<OrderLine> lines = new ArrayList<>();

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL)
    private List<OrderStatusHistory> history = new ArrayList<>();

    protected CustomerOrder() {
        // required by JPA
    }

    public CustomerOrder(UUID id, UUID customerId, String customerDisplayName, UUID storeId, String storeName,
                         Instant createdAt) {
        this.id = id;
        this.customerId = customerId;
        this.customerDisplayName = customerDisplayName;
        this.storeId = storeId;
        this.storeName = storeName;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    /** Links the line to this order (both sides of the relation). */
    public void addLine(OrderLine line) {
        line.setOrder(this);
        lines.add(line);
    }

    /** Links the history entry to this order (both sides of the relation). */
    public void addHistory(OrderStatusHistory entry) {
        entry.setOrder(this);
        history.add(entry);
    }

    public UUID getId() {
        return id;
    }

    public Checkout getCheckout() {
        return checkout;
    }

    void setCheckout(Checkout checkout) {
        this.checkout = checkout;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public String getCustomerDisplayName() {
        return customerDisplayName;
    }

    public UUID getStoreId() {
        return storeId;
    }

    public String getStoreName() {
        return storeName;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public void setStatus(OrderStatus status) {
        this.status = status;
    }

    public String getPickupCode() {
        return pickupCode;
    }

    public void setPickupCode(String pickupCode) {
        this.pickupCode = pickupCode;
    }

    public Instant getPickupSlotStart() {
        return pickupSlotStart;
    }

    public Instant getPickupSlotEnd() {
        return pickupSlotEnd;
    }

    public void setPickupSlot(Instant start, Instant end) {
        this.pickupSlotStart = start;
        this.pickupSlotEnd = end;
    }

    public long getTotalAmount() {
        return totalAmount;
    }

    public void setTotalAmount(long totalAmount) {
        this.totalAmount = totalAmount;
    }

    public PaymentMode getPaymentMode() {
        return paymentMode;
    }

    public void setPaymentMode(PaymentMode paymentMode) {
        this.paymentMode = paymentMode;
    }

    public PaymentStatus getPaymentStatus() {
        return paymentStatus;
    }

    public void setPaymentStatus(PaymentStatus paymentStatus) {
        this.paymentStatus = paymentStatus;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public List<OrderLine> getLines() {
        return lines;
    }

    public List<OrderStatusHistory> getHistory() {
        return history;
    }
}
