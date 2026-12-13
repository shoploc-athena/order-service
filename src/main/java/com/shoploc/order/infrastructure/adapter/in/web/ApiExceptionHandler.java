package com.shoploc.order.infrastructure.adapter.in.web;

import java.util.Comparator;
import java.util.Map;
import com.shoploc.order.application.port.out.StoreServiceUnavailableException;
import com.shoploc.order.domain.exception.CartItemNotFoundException;
import com.shoploc.order.domain.exception.CartModifiedException;
import com.shoploc.order.domain.exception.CartStoreConflictException;
import com.shoploc.order.domain.exception.EmptyCartException;
import com.shoploc.order.domain.exception.InsufficientStockException;
import com.shoploc.order.domain.exception.InvalidPickupSlotException;
import com.shoploc.order.domain.exception.InvalidQuantityException;
import com.shoploc.order.domain.exception.PaymentModeNotAllowedException;
import com.shoploc.order.domain.exception.StoreNotFoundException;
import com.shoploc.order.domain.exception.UnavailableArticlesException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Turns the business exceptions into HTTP errors (application/problem+json).
 * Each problem has a stable "code" that the frontend can test, like in the other services.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);
    private static final String CODE = "code";

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleInvalidBody(MethodArgumentNotValidException e) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Invalid request", "VALIDATION_ERROR");
        problem.setProperty("errors", e.getBindingResult().getFieldErrors().stream()
                .sorted(Comparator.comparing(FieldError::getField))
                .map(error -> Map.of("field", error.getField(), "message", String.valueOf(error.getDefaultMessage())))
                .toList());
        return problem;
    }

    /** Malformed JSON, unknown property, unknown payment mode or value of the wrong type. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleUnreadableBody(HttpMessageNotReadableException e) {
        return problem(HttpStatus.BAD_REQUEST, "Malformed JSON, unknown property or value of the wrong type",
                "INVALID_BODY");
    }

    /** A path variable of the wrong type, for example an article id that is not a UUID. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleInvalidParameter(MethodArgumentTypeMismatchException e) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid value for " + e.getName(), "INVALID_PARAMETER");
    }

    @ExceptionHandler(InvalidQuantityException.class)
    public ProblemDetail handleInvalidQuantity(InvalidQuantityException e) {
        return problem(HttpStatus.BAD_REQUEST, e.getMessage(), "INVALID_QUANTITY");
    }

    @ExceptionHandler(CartItemNotFoundException.class)
    public ProblemDetail handleCartItemNotFound(CartItemNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, e.getMessage(), "CART_ITEM_NOT_FOUND");
    }

    @ExceptionHandler(CartStoreConflictException.class)
    public ProblemDetail handleCartStoreConflict(CartStoreConflictException e) {
        ProblemDetail problem = problem(HttpStatus.CONFLICT, e.getMessage(), "CART_STORE_CONFLICT");
        problem.setProperty("cartStoreId", e.getCartStoreId());
        return problem;
    }

    @ExceptionHandler(CartModifiedException.class)
    public ProblemDetail handleCartModified(CartModifiedException e) {
        return problem(HttpStatus.CONFLICT, e.getMessage(), "CART_MODIFIED");
    }

    @ExceptionHandler(EmptyCartException.class)
    public ProblemDetail handleEmptyCart(EmptyCartException e) {
        return problem(HttpStatus.BAD_REQUEST, e.getMessage(), "EMPTY_CART");
    }

    @ExceptionHandler(InvalidPickupSlotException.class)
    public ProblemDetail handleInvalidSlot(InvalidPickupSlotException e) {
        return problem(HttpStatus.BAD_REQUEST, e.getMessage(), "INVALID_PICKUP_SLOT");
    }

    @ExceptionHandler(StoreNotFoundException.class)
    public ProblemDetail handleStoreNotFound(StoreNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, e.getMessage(), "STORE_NOT_FOUND");
    }

    @ExceptionHandler(UnavailableArticlesException.class)
    public ProblemDetail handleUnavailableArticles(UnavailableArticlesException e) {
        ProblemDetail problem = problem(HttpStatus.CONFLICT, "Some articles are not available any more",
                "ARTICLES_UNAVAILABLE");
        problem.setProperty("articleIds", e.getArticleIds());
        return problem;
    }

    @ExceptionHandler(InsufficientStockException.class)
    public ProblemDetail handleInsufficientStock(InsufficientStockException e) {
        ProblemDetail problem = problem(HttpStatus.CONFLICT, "Not enough stock for some articles", "INSUFFICIENT_STOCK");
        problem.setProperty("articleIds", e.getArticleIds());
        return problem;
    }

    @ExceptionHandler(PaymentModeNotAllowedException.class)
    public ProblemDetail handlePaymentMode(PaymentModeNotAllowedException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage(), "PAYMENT_MODE_NOT_ALLOWED");
    }

    /** The cause is logged for the team; the client only gets a fixed message (no internal detail leaks). */
    @ExceptionHandler(StoreServiceUnavailableException.class)
    public ProblemDetail handleStoreServiceUnavailable(StoreServiceUnavailableException e) {
        LOG.warn("store-service unavailable: {}", e.getMessage());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "The store service is unavailable, please try again later",
                "STORE_SERVICE_UNAVAILABLE");
    }

    private static ProblemDetail problem(HttpStatus status, String detail, String code) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty(CODE, code);
        return problem;
    }
}
