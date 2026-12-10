package com.shoploc.order.infrastructure.adapter.out.persistence;

import java.util.UUID;
import com.shoploc.order.domain.OrderLine;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Row of order_line. line_total is checked by the database (line_total = unit_price * quantity). */
@Entity
@Table(name = "order_line")
class OrderLineEntity {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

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

    protected OrderLineEntity() {
        // required by JPA
    }

    OrderLineEntity(UUID orderId, OrderLine line) {
        this.id = UUID.randomUUID();
        this.orderId = orderId;
        this.articleId = line.articleId();
        this.label = line.label();
        this.unitPrice = line.unitPriceCents();
        this.quantity = line.quantity();
        this.lineTotal = line.lineTotalCents();
    }
}
