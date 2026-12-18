package com.shoploc.order.dto;

import com.shoploc.order.entity.CartItem;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Body of PUT /api/cart/items/{articleId}: the new quantity (to remove the article, use DELETE). */
public record ChangeQuantityRequest(
        @Schema(example = "2") @NotNull @Min(1) @Max(CartItem.MAX_QUANTITY) Integer quantity) {
}
