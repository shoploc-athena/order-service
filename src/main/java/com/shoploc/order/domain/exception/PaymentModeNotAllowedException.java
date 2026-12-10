package com.shoploc.order.domain.exception;

import com.shoploc.order.domain.PaymentMode;

/** The payment mode is valid but not accepted yet (for example ONLINE while online payment is disabled). */
public class PaymentModeNotAllowedException extends RuntimeException {

    public PaymentModeNotAllowedException(PaymentMode paymentMode) {
        super("Payment mode not allowed: " + paymentMode);
    }
}
