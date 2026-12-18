package com.shoploc.order.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.shoploc.order.entity.PaymentMode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/**
 * Body of POST /api/orders. It contains no customer id, no article, no price and no total:
 * those come from the token, the cart and the store-service. Unknown properties are refused (400).
 */
public record CreateOrderRequest(
        @Schema(description = "One pickup slot per store of the cart, and only for them")
        @NotEmpty List<@Valid @NotNull Slot> slots,
        @Schema(description = "Only ON_SITE is accepted for now", example = "ON_SITE")
        @NotNull PaymentMode paymentMode) {

    public record Slot(
            @NotNull UUID storeId,
            @Schema(example = "2026-12-18T10:00:00Z") @NotNull Instant pickupSlotStart,
            @Schema(example = "2026-12-18T10:30:00Z") @NotNull Instant pickupSlotEnd) {
    }
}
