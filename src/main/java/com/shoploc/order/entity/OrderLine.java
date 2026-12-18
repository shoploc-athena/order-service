package com.shoploc.order.entity;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * One article of an order (table order_line). The label and the unit price are copied from the catalogue
 * at order time, so later price changes do not modify the order. line_total is checked by the database
 * (line_total = unit_price * quantity).
 */
@Entity
@Table(name = "order_line")
public class OrderLine {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private CustomerOrder order;

    @Column(name = "article_id", nullable = false)
    private UUID articleId;

    @Column(nullable = false)
    private String label;

    @Column(name = "unit_price", nullable = false)
    private long unitPrice;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "line_total", nullable = false)
    private long lineTotal;

    protected OrderLine() {
        // required by JPA
    }

    /** The line total is computed here, with an overflow check, so it always matches the database rule. */
    public OrderLine(UUID articleId, String label, long unitPrice, int quantity) {
        this.articleId = articleId;
        this.label = label;
        this.unitPrice = unitPrice;
        this.quantity = quantity;
        this.lineTotal = Math.multiplyExact(unitPrice, quantity);
    }

    public UUID getId() {
        return id;
    }

    public CustomerOrder getOrder() {
        return order;
    }

    void setOrder(CustomerOrder order) {
        this.order = order;
    }

    public UUID getArticleId() {
        return articleId;
    }

    public String getLabel() {
        return label;
    }

    public long getUnitPrice() {
        return unitPrice;
    }

    public int getQuantity() {
        return quantity;
    }

    public long getLineTotal() {
        return lineTotal;
    }
}
