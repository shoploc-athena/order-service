package com.shoploc.order.infrastructure.adapter.out.storeservice;

import java.net.http.HttpClient;
import com.shoploc.order.infrastructure.config.ShoplocProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * HTTP client to the store-service of the same city. The timeout (2 s by default) applies to the connection
 * and to the answer, so a slow store-service can never block an order request for long.
 * <p>
 * No token is sent: the stores and articles are public (GET /api/stores/{id}, GET /api/products), and the
 * stock reservations use the internal key (see HttpStockReservationAdapter). A token on a public route is
 * read by store-service as a user, and a non-user subject such as "order-service" makes the call fail.
 * Retry and circuit breaker are added by GLOP-99.
 */
@Configuration
public class StoreServiceClientConfig {

    @Bean
    public RestClient storeServiceRestClient(ShoplocProperties properties) {
        return builder(properties.storeService()).build();
    }

    /** Separate from the bean so the tests can check the real settings with a mock server. */
    static RestClient.Builder builder(ShoplocProperties.StoreService storeService) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(storeService.timeout()).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(storeService.timeout());
        return RestClient.builder()
                .baseUrl(storeService.url())
                .requestFactory(requestFactory);
    }
}
