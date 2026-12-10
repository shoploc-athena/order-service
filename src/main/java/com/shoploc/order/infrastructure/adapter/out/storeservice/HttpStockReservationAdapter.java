package com.shoploc.order.infrastructure.adapter.out.storeservice;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import com.shoploc.order.application.port.out.StockReservationPort;
import com.shoploc.order.application.port.out.StoreServiceUnavailableException;
import com.shoploc.order.domain.Order;
import com.shoploc.order.domain.OrderLine;
import com.shoploc.order.domain.exception.InsufficientStockException;
import com.shoploc.order.infrastructure.adapter.out.storeservice.StoreServiceJson.ProblemBody;
import com.shoploc.order.infrastructure.adapter.out.storeservice.StoreServiceJson.ReserveBody;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Outbound adapter: reserves the stock of each product of the order (store-service reserves one article
 * per call, idempotent per order id). Services have no stock and are skipped.
 * All the articles without enough stock are collected, so the customer gets the full list.
 * <p>
 * Release on failure, retry and circuit breaker are added by GLOP-99.
 */
@Component
public class HttpStockReservationAdapter implements StockReservationPort {

    static final String INSUFFICIENT_STOCK = "INSUFFICIENT_STOCK";

    private final RestClient storeService;

    public HttpStockReservationAdapter(RestClient storeServiceRestClient) {
        this.storeService = storeServiceRestClient;
    }

    @Override
    public void reserve(Order order) {
        List<UUID> insufficient = new ArrayList<>();
        for (OrderLine line : order.lines()) {
            if (line.stockManaged() && !reserveLine(order, line)) {
                insufficient.add(line.articleId());
            }
        }
        if (!insufficient.isEmpty()) {
            throw new InsufficientStockException(insufficient);
        }
    }

    /** Returns false when store-service answers 409 INSUFFICIENT_STOCK; any other error means unavailable. */
    private boolean reserveLine(Order order, OrderLine line) {
        try {
            storeService.post()
                    .uri("/api/stores/{storeId}/articles/{articleId}/stock/reservations",
                            order.store().id(), line.articleId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ReserveBody(order.id(), line.quantity()))
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (HttpClientErrorException.Conflict e) {
            if (isInsufficientStock(e)) {
                return false;
            }
            throw new StoreServiceUnavailableException("Reservation refused for article " + line.articleId(), e);
        } catch (RestClientException e) {
            throw new StoreServiceUnavailableException("Cannot reserve article " + line.articleId(), e);
        }
    }

    private static boolean isInsufficientStock(HttpClientErrorException conflict) {
        try {
            ProblemBody problem = conflict.getResponseBodyAs(ProblemBody.class);
            return problem != null && INSUFFICIENT_STOCK.equals(problem.code());
        } catch (RestClientException unreadableBody) {
            return false;
        }
    }
}
