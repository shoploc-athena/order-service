package com.shoploc.order.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.shoploc.order.client.StoreServiceJson.ProblemBody;
import com.shoploc.order.client.StoreServiceJson.ProductBody;
import com.shoploc.order.client.StoreServiceJson.ProductPage;
import com.shoploc.order.client.StoreServiceJson.ReserveOrderBody;
import com.shoploc.order.client.StoreServiceJson.StoreBody;
import com.shoploc.order.config.ShoplocProperties;
import com.shoploc.order.exception.InsufficientStockException;
import com.shoploc.order.exception.StoreServiceUnavailableException;
import com.shoploc.order.exception.UnavailableArticlesException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * The only class that calls store-service (same city). Every HTTP problem becomes an exception of this service:
 * the callers never see HTTP details.
 * <ul>
 *   <li>Catalogue: public routes, no token sent (a token on a public route would be read as a user).</li>
 *   <li>Stock: internal routes (GLOP-168), protected by the key shared between the services
 *       (X-Internal-Api-Key). They are not exposed by the gateway.</li>
 * </ul>
 * Retry and circuit breaker are added by GLOP-99.
 */
@Component
public class StoreServiceClient {

    /** Biggest page allowed by store-service. */
    static final int PAGE_SIZE = 100;
    static final String API_KEY_HEADER = "X-Internal-Api-Key";
    static final String INSUFFICIENT_STOCK = "INSUFFICIENT_STOCK";
    static final String ARTICLE_NOT_FOUND = "ARTICLE_NOT_FOUND";
    static final String RESERVATION_NOT_FOUND = "RESERVATION_NOT_FOUND";
    private static final String PRODUCT = "PRODUCT";

    private static final Logger LOG = LoggerFactory.getLogger(StoreServiceClient.class);

    private final RestClient storeService;
    private final String internalApiKey;

    public StoreServiceClient(RestClient storeServiceRestClient, ShoplocProperties properties) {
        this.storeService = storeServiceRestClient;
        this.internalApiKey = properties.storeService().internalApiKey();
    }

    // ---------- catalogue ----------

    /** GET /api/stores/{id}: empty when the store is unknown or disabled (404). */
    public Optional<CatalogStore> findActiveStore(UUID storeId) {
        try {
            StoreBody store = storeService.get().uri("/api/stores/{id}", storeId).retrieve().body(StoreBody.class);
            if (store == null) {
                throw new StoreServiceUnavailableException("Empty store answer for " + storeId, null);
            }
            return Optional.of(new CatalogStore(store.id(), store.name()));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        } catch (RestClientException e) {
            throw new StoreServiceUnavailableException("Cannot read store " + storeId, e);
        }
    }

    /** GET /api/products?storeId=...: reads all the pages, and stops at the first page that is not full. */
    public List<CatalogArticle> findPublishedArticles(UUID storeId) {
        List<CatalogArticle> articles = new ArrayList<>();
        int page = 0;
        List<ProductBody> content;
        do {
            content = readPage(storeId, page);
            content.forEach(product -> articles.add(toArticle(product)));
            page++;
        } while (content.size() == PAGE_SIZE);
        return articles;
    }

    private List<ProductBody> readPage(UUID storeId, int page) {
        try {
            ProductPage body = storeService.get()
                    .uri("/api/products?storeId={storeId}&page={page}&size={size}", storeId, page, PAGE_SIZE)
                    .retrieve()
                    .body(ProductPage.class);
            return body == null || body.content() == null ? List.of() : body.content();
        } catch (RestClientException e) {
            throw new StoreServiceUnavailableException("Cannot read the articles of store " + storeId, e);
        }
    }

    /**
     * A missing inStock is read as out of stock: the cart never offers an article it cannot confirm.
     * A missing, zero or negative price is refused as unavailable (503): free articles are out of the scope of
     * ShopLoc, so such a price is a broken answer, and no order is ever created at a price of 0.
     */
    private static CatalogArticle toArticle(ProductBody product) {
        if (product.priceCents() == null || product.priceCents() <= 0) {
            throw new StoreServiceUnavailableException("Invalid price for article " + product.id(), null);
        }
        return new CatalogArticle(product.id(), product.name(), product.priceCents(), PRODUCT.equals(product.type()),
                Boolean.TRUE.equals(product.inStock()));
    }

    // ---------- stock ----------

    /**
     * POST /internal/stock-reservations: reserves all the products of the order, or none (one call per order).
     * 201 (reserved) and 200 (same order already reserved: nothing taken twice) are both a success.
     * Nothing is called when the order has no product.
     *
     * @throws InsufficientStockException  409 INSUFFICIENT_STOCK, with every article that is short
     * @throws UnavailableArticlesException 404 ARTICLE_NOT_FOUND, with the unknown articles
     * @throws StoreServiceUnavailableException any other answer, a timeout or a network error
     */
    public void reserveStock(UUID orderId, List<StockLine> products) {
        if (products.isEmpty()) {
            return;
        }
        try {
            storeService.post()
                    .uri("/internal/stock-reservations")
                    .header(API_KEY_HEADER, internalApiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ReserveOrderBody(orderId, products))
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException e) {
            ProblemBody problem = readProblem(e);
            if (INSUFFICIENT_STOCK.equals(problem.code())) {
                throw new InsufficientStockException(problem.articleIds());
            }
            if (ARTICLE_NOT_FOUND.equals(problem.code())) {
                throw new UnavailableArticlesException(problem.articleIds());
            }
            throw new StoreServiceUnavailableException("Reservation refused for order " + orderId, e);
        } catch (RestClientException e) {
            throw new StoreServiceUnavailableException("Cannot reserve the stock of order " + orderId, e);
        }
    }

    /**
     * POST /internal/stock-reservations/{orderId}/release: gives the stock back. 200 (released or already
     * released) is a success; 404 RESERVATION_NOT_FOUND means there was nothing to release at that moment.
     * Known limit (GLOP-99): after a timeout, the delayed reservation can still arrive after this 404.
     *
     * @throws StoreServiceUnavailableException any other answer, a timeout or a network error
     */
    public void releaseStock(UUID orderId) {
        try {
            storeService.post()
                    .uri("/internal/stock-reservations/{orderId}/release", orderId)
                    .header(API_KEY_HEADER, internalApiKey)
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException e) {
            if (RESERVATION_NOT_FOUND.equals(readProblem(e).code())) {
                return;
            }
            throw releaseFailed(orderId, e);
        } catch (RestClientException e) {
            throw releaseFailed(orderId, e);
        }
    }

    /** Logged here because the caller may only keep it as a suppressed exception: the stock stays reserved. */
    private static StoreServiceUnavailableException releaseFailed(UUID orderId, RestClientException cause) {
        LOG.warn("Cannot release the stock of order {}: it stays reserved ({})", orderId, cause.getMessage());
        return new StoreServiceUnavailableException("Cannot release the stock of order " + orderId, cause);
    }

    private static ProblemBody readProblem(HttpClientErrorException error) {
        try {
            ProblemBody problem = error.getResponseBodyAs(ProblemBody.class);
            return problem == null ? ProblemBody.EMPTY : problem;
        } catch (RestClientException unreadableBody) {
            return ProblemBody.EMPTY;
        }
    }
}
