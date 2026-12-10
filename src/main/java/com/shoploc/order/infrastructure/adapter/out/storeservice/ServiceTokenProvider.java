package com.shoploc.order.infrastructure.adapter.out.storeservice;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import javax.crypto.spec.SecretKeySpec;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.shoploc.order.infrastructure.config.ShoplocProperties;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/**
 * Creates the token that order-service sends to store-service. store-service only accepts reservation
 * calls from the role ORDER_SERVICE, and checks the signature and the city like for a user token.
 * The token lives 5 minutes and a new one is signed for every call (an HMAC signature costs microseconds,
 * and there is no cache to get wrong).
 */
@Component
public class ServiceTokenProvider {

    static final String SUBJECT = "order-service";
    static final String ROLE = "ORDER_SERVICE";
    static final Duration LIFETIME = Duration.ofMinutes(5);

    private final JwtEncoder encoder;
    private final String city;
    private final Clock clock;

    public ServiceTokenProvider(ShoplocProperties properties, Clock clock) {
        byte[] secret = properties.jwt().secret().getBytes(StandardCharsets.UTF_8);
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(new SecretKeySpec(secret, "HmacSHA256")));
        this.city = properties.city();
        this.clock = clock;
    }

    public String createToken() {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(SUBJECT)
                .claim("city", city)
                .claim("role", ROLE)
                .issuedAt(now)
                .expiresAt(now.plus(LIFETIME))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
