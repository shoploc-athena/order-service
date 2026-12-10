package com.shoploc.order.infrastructure.adapter.in.web;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.shoploc.order.domain.Checkout;
import com.shoploc.order.domain.Order;
import com.shoploc.order.domain.OrderLine;
import com.shoploc.order.domain.OrderStatus;
import com.shoploc.order.domain.PaymentStatus;

/** Body of the 201 answer of POST /api/orders. All amounts are integer cents. */
public record CheckoutResponse(UUID checkoutId, long totalCents, List<OrderResponse> orders) {

    public record OrderResponse(UUID id, UUID storeId, String storeName, List<LineResponse> lines, long totalCents,
                                Instant pickupSlotStart, Instant pickupSlotEnd, String pickupCode,
                                OrderStatus status, PaymentStatus paymentStatus) {
    }

    public record LineResponse(UUID articleId, String label, long unitPriceCents, int quantity, long lineTotalCents) {
    }

    static CheckoutResponse from(Checkout checkout) {
        return new CheckoutResponse(checkout.id(), checkout.totalCents(),
                checkout.orders().stream().map(CheckoutResponse::from).toList());
    }

    private static OrderResponse from(Order order) {
        return new OrderResponse(order.id(), order.store().id(), order.store().name(),
                order.lines().stream().map(CheckoutResponse::from).toList(), order.totalCents(),
                order.pickupSlot().start(), order.pickupSlot().end(), order.pickupCode(),
                order.status(), order.paymentStatus());
    }

    private static LineResponse from(OrderLine line) {
        return new LineResponse(line.articleId(), line.label(), line.unitPriceCents(), line.quantity(),
                line.lineTotalCents());
    }
}
