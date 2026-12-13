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

    /** POST /internal/stock-reservations: the products of one order, reserved all together or not at all. */
    record ReserveOrderBody(UUID orderId, List<LineBody> lines) {
    }

    record LineBody(UUID articleId, int quantity) {
    }

    /**
     * The ProblemDetail of a store-service error. "code" tells why (for example INSUFFICIENT_STOCK) and,
     * for INSUFFICIENT_STOCK and ARTICLE_NOT_FOUND, "articles" lists every article in error.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ProblemBody(String code, List<ArticleBody> articles) {

        /** Used when the error body cannot be read: no code, no article. */
        static final ProblemBody EMPTY = new ProblemBody(null, List.of());

        List<UUID> articleIds() {
            return articles == null ? List.of() : articles.stream().map(ArticleBody::articleId).toList();
        }
    }

    /** One article of a ProblemDetail; store-service also sends "requested" and "available", not used here. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ArticleBody(UUID articleId) {
    }
}
