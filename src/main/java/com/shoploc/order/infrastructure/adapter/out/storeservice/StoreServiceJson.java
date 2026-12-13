package com.shoploc.order.infrastructure.adapter.out.storeservice;

import java.util.List;
import java.util.UUID;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * The JSON bodies exchanged with store-service. Only the fields we use are declared; the others are ignored,
 * so a new field in store-service does not break order-service.
 */
final class StoreServiceJson {

    private StoreServiceJson() {
    }

    /** GET /api/stores/{id} (answers 404 for an unknown or disabled store). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record StoreBody(UUID id, String name) {
    }

    /** GET /api/products?storeId=...: a page of published articles of active stores. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ProductPage(List<ProductBody> content) {
    }

    /**
     * @param type    PRODUCT (has a stock) or SERVICE (no stock)
     * @param inStock always true for a service; for a product, true while some stock is available
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ProductBody(UUID id, String name, Long priceCents, String type, Boolean inStock) {
    }

    /** POST /api/stores/{storeId}/articles/{articleId}/stock/reservations */
    record ReserveBody(UUID orderId, int quantity) {
    }

    /** The ProblemDetail of a store-service error; "code" tells why (for example INSUFFICIENT_STOCK). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ProblemBody(String code) {
    }
}
