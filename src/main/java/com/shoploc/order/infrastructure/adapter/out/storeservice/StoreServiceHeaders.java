package com.shoploc.order.infrastructure.adapter.out.storeservice;

import java.io.IOException;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/** Adds to every call to store-service the service token and the X-City header (city of this instance). */
public class StoreServiceHeaders implements ClientHttpRequestInterceptor {

    static final String CITY_HEADER = "X-City";

    private final ServiceTokenProvider tokens;
    private final String city;

    public StoreServiceHeaders(ServiceTokenProvider tokens, String city) {
        this.tokens = tokens;
        this.city = city;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        request.getHeaders().setBearerAuth(tokens.createToken());
        request.getHeaders().set(CITY_HEADER, city);
        return execution.execute(request, body);
    }
}
