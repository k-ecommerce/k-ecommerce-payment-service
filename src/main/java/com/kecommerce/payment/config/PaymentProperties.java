package com.kecommerce.payment.config;

import com.kecommerce.payment.domain.PaymentMode;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "payment")
public record PaymentProperties(PaymentMode mode, String rejectReason) {

    public PaymentProperties {
        if (mode == null) {
            mode = PaymentMode.APPROVE;
        }
        if (rejectReason == null || rejectReason.isBlank()) {
            rejectReason = "Payment rejected in demo mode";
        }
    }
}
