package com.kecommerce.payment.service;

import com.kecommerce.payment.config.PaymentProperties;
import com.kecommerce.payment.contract.EventEnvelope;
import com.kecommerce.payment.contract.OrderCreatedPayload;
import com.kecommerce.payment.contract.PaymentApprovedPayload;
import com.kecommerce.payment.contract.PaymentRejectedPayload;
import com.kecommerce.payment.domain.Payment;
import com.kecommerce.payment.domain.PaymentEventLog;
import com.kecommerce.payment.domain.PaymentMode;
import com.kecommerce.payment.domain.PaymentStatus;
import com.kecommerce.payment.kafka.PaymentEventPublisher;
import com.kecommerce.payment.repository.PaymentEventLogRepository;
import com.kecommerce.payment.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentProcessor {

    private static final Logger log = LoggerFactory.getLogger(PaymentProcessor.class);

    private final PaymentProperties properties;
    private final PaymentRepository paymentRepository;
    private final PaymentEventLogRepository eventLogRepository;
    private final PaymentEventPublisher eventPublisher;

    public PaymentProcessor(PaymentProperties properties,
                            PaymentRepository paymentRepository,
                            PaymentEventLogRepository eventLogRepository,
                            PaymentEventPublisher eventPublisher) {
        this.properties = properties;
        this.paymentRepository = paymentRepository;
        this.eventLogRepository = eventLogRepository;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Idempotently records a demo payment decision for an order.created event and publishes
     * payment.approved or payment.rejected. A duplicate orderId is recorded in the event log and
     * neither creates a new payment nor re-publishes a decision event.
     */
    @Transactional
    public Payment processOrderCreated(EventEnvelope<OrderCreatedPayload> envelope) {
        if (envelope == null || envelope.payload() == null) {
            throw new InvalidEventException("order.created event has no payload");
        }
        OrderCreatedPayload payload = envelope.payload();
        if (payload.orderId() == null || payload.checkoutId() == null
                || payload.userId() == null || payload.userId().isBlank()
                || payload.totalAmount() == null || payload.totalAmount().signum() < 0) {
            throw new InvalidEventException("order.created payload is missing required fields");
        }

        Optional<Payment> existing = paymentRepository.findByOrderId(payload.orderId());
        if (existing.isPresent()) {
            Payment payment = existing.get();
            eventLogRepository.save(PaymentEventLog.of(
                    envelope.eventId(), envelope.eventType(), payload.orderId(), "DUPLICATE_IGNORED",
                    "Payment already exists for order " + payload.orderId() + " with status " + payment.getStatus()));
            log.info("Duplicate order.created ignored for orderId={}, existing paymentId={}",
                    payload.orderId(), payment.getId());
            return payment;
        }

        PaymentMode mode = properties.mode() == null ? PaymentMode.APPROVE : properties.mode();
        boolean approved = mode == PaymentMode.APPROVE;
        PaymentStatus status = approved ? PaymentStatus.APPROVED : PaymentStatus.REJECTED;
        String reason = approved ? null : properties.rejectReason();
        BigDecimal amount = payload.totalAmount().setScale(2, RoundingMode.HALF_UP);

        Payment payment = new Payment(
                UUID.randomUUID(),
                payload.orderId(),
                payload.checkoutId(),
                payload.userId(),
                amount,
                status,
                reason,
                Instant.now());
        paymentRepository.saveAndFlush(payment);

        String correlationId = envelope.correlationId() == null || envelope.correlationId().isBlank()
                ? payload.checkoutId().toString()
                : envelope.correlationId();

        if (approved) {
            PaymentApprovedPayload outPayload = new PaymentApprovedPayload(
                    payment.getId(), payload.orderId(), payload.checkoutId(), payload.userId(),
                    amount, PaymentStatus.APPROVED.name());
            eventPublisher.publish(
                    PaymentEventPublisher.PAYMENT_APPROVED_TOPIC,
                    payload.orderId().toString(),
                    EventEnvelope.of(PaymentEventPublisher.PAYMENT_APPROVED_TOPIC, correlationId, outPayload));
        } else {
            PaymentRejectedPayload outPayload = new PaymentRejectedPayload(
                    payment.getId(), payload.orderId(), payload.checkoutId(), payload.userId(),
                    amount, PaymentStatus.REJECTED.name(), reason);
            eventPublisher.publish(
                    PaymentEventPublisher.PAYMENT_REJECTED_TOPIC,
                    payload.orderId().toString(),
                    EventEnvelope.of(PaymentEventPublisher.PAYMENT_REJECTED_TOPIC, correlationId, outPayload));
        }

        eventLogRepository.save(PaymentEventLog.of(
                envelope.eventId(),
                envelope.eventType(),
                payload.orderId(),
                approved ? "APPROVED" : "REJECTED",
                approved
                        ? "Payment approved for order " + payload.orderId() + " amount " + amount
                        : "Payment rejected for order " + payload.orderId() + ": " + reason));

        log.info("Payment decision for orderId={} paymentId={} status={} mode={}",
                payload.orderId(), payment.getId(), status, mode);
        return payment;
    }
}
