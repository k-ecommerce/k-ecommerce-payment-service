package com.kecommerce.payment.contract;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record OrderCreatedPayload(
        UUID orderId,
        UUID checkoutId,
        String userId,
        BigDecimal totalAmount) {
}
