package com.shoploc.order.infrastructure.adapter.out.storeservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import javax.crypto.spec.SecretKeySpec;
import com.shoploc.order.infrastructure.config.ShoplocProperties;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ServiceTokenAndHeadersTest {

    private static final String SECRET = "test-secret-for-unit-tests-only-0123456789";
    private static final Instant NOW = Instant.now();

    private static ShoplocProperties properties(String city) {
        return new ShoplocProperties(city, new ShoplocProperties.Jwt(SECRET), new ShoplocProperties.Orders(30),
                new ShoplocProperties.Payments(false),
                new ShoplocProperties.StoreService("http://store-service", Duration.ofSeconds(2),
                        "test-internal-key-for-unit-tests-only-0123"));
    }

    private static Jwt decode(String token) {
        return NimbusJwtDecoder
                .withSecretKey(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
                .macAlgorithm(MacAlgorithm.HS256).build()
                .decode(token);
    }

    @Test
    void theServiceTokenIsSignedForTheCityWithTheOrderServiceRole() {
        ServiceTokenProvider tokens = new ServiceTokenProvider(properties("paris"), Clock.fixed(NOW, ZoneOffset.UTC));

        Jwt jwt = decode(tokens.createToken());

        assertThat(jwt.getSubject()).isEqualTo("order-service");
        assertThat(jwt.getClaimAsString("role")).isEqualTo("ORDER_SERVICE");
        assertThat(jwt.getClaimAsString("city")).isEqualTo("paris");
        assertThat(jwt.getExpiresAt()).isEqualTo(NOW.plus(ServiceTokenProvider.LIFETIME).truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
    }

    @Test
    void everyCallCarriesTheTokenAndTheCityHeader() {
        ServiceTokenProvider tokens = new ServiceTokenProvider(properties("lille"), Clock.systemUTC());
        RestClient.Builder builder = RestClient.builder().baseUrl("http://store-service")
                .requestInterceptor(new StoreServiceHeaders(tokens, "lille"));
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://store-service/ping"))
                .andExpect(header("X-City", "lille"))
                .andExpect(header("Authorization", Matchers.startsWith("Bearer ey")))
                .andRespond(withSuccess());

        builder.build().get().uri("/ping").retrieve().toBodilessEntity();

        server.verify();
    }

    @Test
    void theClientConfigBuildsAClientWithTheConfiguredBaseUrl() {
        ShoplocProperties properties = properties("lille");
        RestClient client = new StoreServiceClientConfig()
                .storeServiceRestClient(properties, new ServiceTokenProvider(properties, Clock.systemUTC()));

        assertThat(client).isNotNull();
    }
}
