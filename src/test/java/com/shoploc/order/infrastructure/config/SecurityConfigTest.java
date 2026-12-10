package com.shoploc.order.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;

/** Multi-city isolation at the token level: each instance only accepts the tokens of its own city. */
class SecurityConfigTest {

    private static Jwt token(String city, String role) {
        Jwt.Builder builder = Jwt.withTokenValue("token").header("alg", "HS256").subject("user")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60));
        if (city != null) {
            builder.claim("city", city);
        }
        if (role != null) {
            builder.claim("role", role);
        }
        return builder.build();
    }

    @Test
    void theLilleInstanceAcceptsLilleTokensAndRefusesParisTokens() {
        OAuth2TokenValidator<Jwt> lille = SecurityConfig.cityValidator("lille");

        assertThat(lille.validate(token("lille", "CUSTOMER")).hasErrors()).isFalse();
        assertThat(lille.validate(token("paris", "CUSTOMER")).hasErrors()).isTrue();
        assertThat(lille.validate(token(null, "CUSTOMER")).hasErrors()).isTrue();
    }

    @Test
    void theParisInstanceAcceptsParisTokensAndRefusesLilleTokens() {
        OAuth2TokenValidator<Jwt> paris = SecurityConfig.cityValidator("paris");

        assertThat(paris.validate(token("paris", "CUSTOMER")).hasErrors()).isFalse();
        assertThat(paris.validate(token("lille", "CUSTOMER")).hasErrors()).isTrue();
    }

    @Test
    void theRoleClaimBecomesARoleAuthority() {
        var converter = SecurityConfig.jwtAuthenticationConverter();

        // Spring Security 7 also adds a FACTOR_BEARER authority: only the ROLE_ ones are checked here
        assertThat(roles(converter.convert(token("lille", "CUSTOMER")).getAuthorities()))
                .containsExactly("ROLE_CUSTOMER");
        assertThat(roles(converter.convert(token("lille", null)).getAuthorities())).isEmpty();
    }

    private static java.util.List<String> roles(java.util.Collection<? extends GrantedAuthority> authorities) {
        return authorities.stream().map(GrantedAuthority::getAuthority).filter(name -> name.startsWith("ROLE_")).toList();
    }
}
