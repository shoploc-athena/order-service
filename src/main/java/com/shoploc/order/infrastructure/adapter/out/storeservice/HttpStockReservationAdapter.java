package com.shoploc.order.infrastructure.adapter.out.storeservice;

import java.util.List;
import java.util.UUID;
import com.shoploc.order.application.port.out.StockReservationPort;
import com.shoploc.order.application.port.out.StoreServiceUnavailableException;
import com.shoploc.order.domain.Order;
import com.shoploc.order.domain.OrderLine;
import com.shoploc.order.domain.exception.InsufficientStockException;
import com.shoploc.order.domain.exception.UnavailableArticlesException;
import com.shoploc.order.infrastructure.adapter.out.storeservice.StoreServiceJson.LineBody;
import com.shoploc.order.infrastructure.adapter.out.storeservice.StoreServiceJson.ProblemBody;
import com.shoploc.order.infrastructure.adapter.out.storeservice.StoreServiceJson.ReserveOrderBody;
import com.shoploc.order.infrastructure.config.ShoplocProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Outbound adapter: reserves and releases the stock of an order through the internal API of store-service
 * (GLOP-168). One call per order: store-service reserves all the products or none, so a missing article
 * never leaves the other ones reserved. Services have no stock and are not sent.
 * <p>
 * The /internal/** routes are not exposed by the gateway and are protected by a key shared between the
 * services (X-Internal-Api-Key), not by a user token.
 * Retry and circuit breaker are added by GLOP-99.
 */
@Component
public class HttpStockReservationAdapter implements StockReservationPort {

    static final String API_KEY_HEADER = "X-Internal-Api-Key";
    static final String INSUFFICIENT_STOCK = "INSUFFICIENT_STOCK";
    static final String ARTICLE_NOT_FOUND = "ARTICLE_NOT_FOUND";
    static final String RESERVATION_NOT_FOUND = "RESERVATION_NOT_FOUND";

    private static final Logger LOG = LoggerFactory.getLogger(HttpStockReservationAdapter.class);

    private final RestClient storeService;
    private final String internalApiKey;

    public HttpStockReservationAdapter(RestClient storeServiceRestClient, ShoplocProperties properties) {
        this.storeService = storeServiceRestClient;
        this.internalApiKey = properties.storeService().internalApiKey();
    }

    /**
     * 201 (reserved) and 200 (same order already reserved: nothing taken twice) are both a success.
     * 409 INSUFFICIENT_STOCK and 404 ARTICLE_NOT_FOUND list the articles to fix; any other answer is a
     * problem on the store-service side, reported as unavailable.
     */
    @Override
    public void reserve(Order order) {
        List<LineBody> products = order.lines().stream()
                .filter(OrderLine::stockManaged)
                .map(line -> new LineBody(line.articleId(), line.quantity()))
                .toList();
        if (products.isEmpty()) {
            return;
        }
        try {
            storeService.post()
                    .uri("/internal/stock-reservations")
                    .header(API_KEY_HEADER, internalApiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ReserveOrderBody(order.id(), products))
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
            throw new StoreServiceUnavailableException("Reservation refused for order " + order.id(), e);
        } catch (RestClientException e) {
            throw new StoreServiceUnavailableException("Cannot reserve the stock of order " + order.id(), e);
        }
    }

    /** 200 (released or already released) is a success; 404 RESERVATION_NOT_FOUND means nothing to release. */
    @Override
    public void release(UUID orderId) {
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
