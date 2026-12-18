package com.shoploc.order.dto;

import java.util.UUID;
import com.shoploc.order.entity.CartItem;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Body of POST /api/cart/items. It contains no price: the price is read from the store-service.
 * Unknown properties are refused (400).
 */
public record AddCartItemRequest(
        @Schema(description = "The store that sells the article") @NotNull UUID storeId,
        @NotNull UUID articleId,
        @Schema(example = "1") @NotNull @Min(1) @Max(CartItem.MAX_QUANTITY) Integer quantity) {
}
