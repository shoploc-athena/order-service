package com.shoploc.order.controller;

import java.util.UUID;
import com.shoploc.order.config.OpenApiConfig;
import com.shoploc.order.dto.CheckoutResponse;
import com.shoploc.order.dto.CreateOrderRequest;
import com.shoploc.order.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller of the orders: it reads the customer from the token, validates the body (@Valid) and hands
 * over to {@link OrderService}. No business rule here, and never a direct access to a repository.
 */
@RestController
@RequestMapping("/api/orders")
@Tag(name = "Orders", description = "Click and collect orders of the customer")
public class OrderController {

    /** The user-service token has no name claim yet: this value is stored when it is missing. */
    static final String DEFAULT_DISPLAY_NAME = "Client";

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    @SecurityRequirement(name = OpenApiConfig.BEARER)
    @Operation(summary = "Turn the cart of the authenticated customer into orders (one per store)",
            description = "The customer is the subject of the token. Prices and totals are read from the "
                    + "store-service, never from the request. The stock is reserved, then the orders are saved "
                    + "CONFIRMED / TO_PAY and the cart is emptied in the same transaction.",
            responses = {
                    @ApiResponse(responseCode = "201", description = "Orders created"),
                    @ApiResponse(responseCode = "400", description = "Invalid body, empty cart or invalid pickup slot "
                            + "(VALIDATION_ERROR, INVALID_BODY, EMPTY_CART, INVALID_PICKUP_SLOT)"),
                    @ApiResponse(responseCode = "401", description = "Missing, expired, invalid or other-city token"),
                    @ApiResponse(responseCode = "403", description = "The caller is not a customer"),
                    @ApiResponse(responseCode = "404", description = "A store of the cart is unknown or disabled (STORE_NOT_FOUND)"),
                    @ApiResponse(responseCode = "409", description = "Unpublished articles (ARTICLES_UNAVAILABLE) or "
                            + "insufficient stock (INSUFFICIENT_STOCK), with the list in articleIds"),
                    @ApiResponse(responseCode = "422", description = "Payment mode not allowed (PAYMENT_MODE_NOT_ALLOWED)"),
                    @ApiResponse(responseCode = "503", description = "store-service unreachable (STORE_SERVICE_UNAVAILABLE)")})
    public ResponseEntity<CheckoutResponse> create(@AuthenticationPrincipal Jwt jwt,
                                                   @Valid @RequestBody CreateOrderRequest request) {
        CheckoutResponse checkout = orderService.createOrder(UUID.fromString(jwt.getSubject()), displayName(jwt),
                request);
        return ResponseEntity.status(HttpStatus.CREATED).body(checkout);
    }

    private static String displayName(Jwt jwt) {
        String name = jwt.getClaimAsString("name");
        return name == null || name.isBlank() ? DEFAULT_DISPLAY_NAME : name;
    }
}
