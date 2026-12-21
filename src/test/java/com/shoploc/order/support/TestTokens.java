package com.shoploc.order.support;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** Signs test tokens exactly like user-service does, with the fake secret of application-test.properties. */
public final class TestTokens {

    public static final String SECRET = "test-secret-for-unit-tests-only-0123456789";

    private TestTokens() {
    }

    public static String token(UUID userId, String city, String role) {
        return token(userId, city, role, null);
    }

    /** @param name optional "name" claim (user-service does not send it yet) */
    public static String token(UUID userId, String city, String role, String name) {
        return token(userId, city, role, name, null);
    }

    /**
     * @param passwordChangeRequired value of the "pwd_change_required" claim, or null to leave the claim out
     *                               (user-service sets it to true on the restricted token of the first login)
     */
    public static String token(UUID userId, String city, String role, String name, Boolean passwordChangeRequired) {
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(
                new ImmutableSecret<>(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256")));
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .subject(userId.toString())
                .claim("city", city)
                .claim("role", role)
                .issuedAt(now)
                .expiresAt(now.plus(15, ChronoUnit.MINUTES));
        if (name != null) {
            claims.claim("name", name);
        }
        if (passwordChangeRequired != null) {
            claims.claim("pwd_change_required", passwordChangeRequired);
        }
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
                .getTokenValue();
    }

    public static String bearer(UUID userId, String city, String role) {
        return "Bearer " + token(userId, city, role);
    }

    /** Restricted token, as issued by user-service at the first login (claim pwd_change_required: true). */
    public static String restrictedBearer(UUID userId, String city, String role) {
        return "Bearer " + token(userId, city, role, null, true);
    }
}
