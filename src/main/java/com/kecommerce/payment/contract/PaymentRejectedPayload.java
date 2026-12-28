package com.kecommerce.payment.contract;

import java.math.BigDecimal;
import java.util.UUID;

public record PaymentRejectedPayload(
        UUID paymentId,
        UUID orderId,
        UUID checkoutId,
        String userId,
        BigDecimal amount,
        String status,
        String reason) {
}
