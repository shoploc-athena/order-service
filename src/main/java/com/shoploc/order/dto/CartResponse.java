package com.shoploc.order.dto;

import java.util.List;
import java.util.UUID;

/**
 * Body of the answers of /api/cart. All amounts are integer cents. {@code totalCents} only counts the
 * available lines: the ones that can be ordered now.
 */
public record CartResponse(List<LineResponse> items, long totalCents) {

    public CartResponse {
        items = List.copyOf(items);
    }

    /**
     * name, unitPriceCents and lineTotalCents are null when the article is not published any more;
     * available is false when the article is not published any more or out of stock.
     */
    public record LineResponse(UUID storeId, UUID articleId, String name, Long unitPriceCents, int quantity,
                               Long lineTotalCents, boolean available) {
    }
}
