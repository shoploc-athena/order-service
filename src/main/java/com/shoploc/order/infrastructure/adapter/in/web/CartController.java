package com.shoploc.order.infrastructure.adapter.in.web;

import java.util.UUID;
import com.shoploc.order.application.port.in.CartUseCase;
import com.shoploc.order.infrastructure.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Inbound adapter for the cart of the authenticated customer. The cart always belongs to the subject
 * of the token: no customer id is ever read from the URL or the body. Every call returns the whole cart.
 */
@RestController
@RequestMapping("/api/cart")
@SecurityRequirement(name = OpenApiConfig.BEARER)
@Tag(name = "Cart", description = "Cart of the customer (articles of one store for now)")
@ApiResponse(responseCode = "401", description = "Missing, expired, invalid or other-city token")
@ApiResponse(responseCode = "403", description = "The caller is not a customer")
public class CartController {

    private final CartUseCase cart;

    public CartController(CartUseCase cart) {
        this.cart = cart;
    }

    @GetMapping
    @Operation(summary = "Read the cart with the current names and prices",
            responses = {
                    @ApiResponse(responseCode = "200", description = "The cart (empty if nothing was added)"),
                    @ApiResponse(responseCode = "503", description = "store-service unreachable (STORE_SERVICE_UNAVAILABLE)")})
    public CartResponse view(@AuthenticationPrincipal Jwt jwt) {
        return CartResponse.from(cart.view(customerId(jwt)));
    }

    @PostMapping("/items")
    @Operation(summary = "Add an article (the quantity is added if the article is already in the cart)",
            responses = {
                    @ApiResponse(responseCode = "200", description = "The cart after the change"),
                    @ApiResponse(responseCode = "400", description = "Invalid body or quantity "
                            + "(VALIDATION_ERROR, INVALID_BODY, INVALID_QUANTITY)"),
                    @ApiResponse(responseCode = "409", description = "Article of another store (CART_STORE_CONFLICT, "
                            + "with cartStoreId), not published in this store (ARTICLES_UNAVAILABLE), out of stock "
                            + "(INSUFFICIENT_STOCK) or cart changed meanwhile (CART_MODIFIED)"),
                    @ApiResponse(responseCode = "503", description = "store-service unreachable (STORE_SERVICE_UNAVAILABLE)")})
    public CartResponse addItem(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AddCartItemRequest request) {
        return CartResponse.from(cart.addItem(request.toCommand(customerId(jwt))));
    }

    @PutMapping("/items/{articleId}")
    @Operation(summary = "Change the quantity of an article of the cart",
            responses = {
                    @ApiResponse(responseCode = "200", description = "The cart after the change"),
                    @ApiResponse(responseCode = "400", description = "Invalid body, id or quantity "
                            + "(VALIDATION_ERROR, INVALID_BODY, INVALID_PARAMETER, INVALID_QUANTITY)"),
                    @ApiResponse(responseCode = "404", description = "The article is not in the cart (CART_ITEM_NOT_FOUND)"),
                    @ApiResponse(responseCode = "409", description = "Cart changed meanwhile (CART_MODIFIED)")})
    public CartResponse changeQuantity(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID articleId,
                                       @Valid @RequestBody ChangeQuantityRequest request) {
        return CartResponse.from(cart.changeQuantity(customerId(jwt), articleId, request.quantity()));
    }

    @DeleteMapping("/items/{articleId}")
    @Operation(summary = "Remove an article from the cart (no error if it is not there)",
            responses = {
                    @ApiResponse(responseCode = "200", description = "The cart after the change"),
                    @ApiResponse(responseCode = "400", description = "Invalid id (INVALID_PARAMETER)"),
                    @ApiResponse(responseCode = "409", description = "Cart changed meanwhile (CART_MODIFIED)")})
    public CartResponse removeItem(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID articleId) {
        return CartResponse.from(cart.removeItem(customerId(jwt), articleId));
    }

    private static UUID customerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
