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
 * Retry and circuit breaker are added by GLOP-99.
 */
@Configuration
public class StoreServiceClientConfig {

    @Bean
    public RestClient storeServiceRestClient(ShoplocProperties properties, ServiceTokenProvider tokens) {
        ShoplocProperties.StoreService storeService = properties.storeService();
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(storeService.timeout()).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(storeService.timeout());
        return RestClient.builder()
                .baseUrl(storeService.url())
                .requestFactory(requestFactory)
                .requestInterceptor(new StoreServiceHeaders(tokens, properties.city()))
                .build();
    }
}
