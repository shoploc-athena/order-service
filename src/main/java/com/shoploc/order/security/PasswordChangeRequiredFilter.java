package com.shoploc.order.security;

import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Runs once the JWT has been checked. user-service issues a restricted token (claim pwd_change_required: true)
 * at the first login of an account whose password must be changed; that token is only valid for
 * POST /api/users/me/password in user-service. order-service has no such route, so every request that
 * carries a restricted token gets 403 PASSWORD_CHANGE_REQUIRED, before the role rules are checked.
 * Not a Spring bean on purpose: it is added only to the security chain (see SecurityConfig).
 */
public class PasswordChangeRequiredFilter extends OncePerRequestFilter {

    /** Name of the claim, as set by user-service (JwtService.PASSWORD_CHANGE_REQUIRED_CLAIM). */
    public static final String PASSWORD_CHANGE_REQUIRED_CLAIM = "pwd_change_required";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (mustChangePassword()) {
            ProblemJsonHandlers.writePasswordChangeRequired(response);
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean mustChangePassword() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication instanceof JwtAuthenticationToken jwtAuth
                && Boolean.TRUE.equals(jwtAuth.getToken().getClaimAsBoolean(PASSWORD_CHANGE_REQUIRED_CLAIM));
    }
}
