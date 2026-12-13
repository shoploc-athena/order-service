package com.shoploc.order.infrastructure.adapter.in.web;

import java.util.List;
import java.util.UUID;
import com.shoploc.order.application.port.in.CartView;

/** Body of the answers of /api/cart. All amounts are integer cents. */
public record CartResponse(List<LineResponse> items, long totalCents) {

    /** name, unitPriceCents and lineTotalCents are null when the article is not published any more. */
    public record LineResponse(UUID storeId, UUID articleId, String name, Long unitPriceCents, int quantity,
                               Long lineTotalCents, boolean available) {
    }

    static CartResponse from(CartView cart) {
        return new CartResponse(cart.lines().stream().map(CartResponse::from).toList(), cart.totalCents());
    }

    private static LineResponse from(CartView.Line line) {
        return new LineResponse(line.storeId(), line.articleId(), line.name(), line.unitPriceCents(), line.quantity(),
                line.lineTotalCents(), line.available());
    }
}
