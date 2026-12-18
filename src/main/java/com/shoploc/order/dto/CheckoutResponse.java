package com.shoploc.order.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.shoploc.order.entity.Checkout;
import com.shoploc.order.entity.CustomerOrder;
import com.shoploc.order.entity.OrderLine;
import com.shoploc.order.entity.OrderStatus;
import com.shoploc.order.entity.PaymentStatus;

/** Body of the 201 answer of POST /api/orders. All amounts are integer cents. */
public record CheckoutResponse(UUID checkoutId, long totalCents, List<OrderResponse> orders) {

    public record OrderResponse(UUID id, UUID storeId, String storeName, List<LineResponse> lines, long totalCents,
                                Instant pickupSlotStart, Instant pickupSlotEnd, String pickupCode,
                                OrderStatus status, PaymentStatus paymentStatus) {
    }

    public record LineResponse(UUID articleId, String label, long unitPriceCents, int quantity, long lineTotalCents) {
    }

    public static CheckoutResponse from(Checkout checkout) {
        return new CheckoutResponse(checkout.getId(), checkout.getTotalAmount(),
                checkout.getOrders().stream().map(CheckoutResponse::from).toList());
    }

    private static OrderResponse from(CustomerOrder order) {
        return new OrderResponse(order.getId(), order.getStoreId(), order.getStoreName(),
                order.getLines().stream().map(CheckoutResponse::from).toList(), order.getTotalAmount(),
                order.getPickupSlotStart(), order.getPickupSlotEnd(), order.getPickupCode(),
                order.getStatus(), order.getPaymentStatus());
    }

    private static LineResponse from(OrderLine line) {
        return new LineResponse(line.getArticleId(), line.getLabel(), line.getUnitPrice(), line.getQuantity(),
                line.getLineTotal());
    }
}
