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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentProcessorTest {

    private static final UUID ORDER_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID CHECKOUT_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final String USER_ID = "demo-user";
    private static final BigDecimal AMOUNT = new BigDecimal("2599.80");

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private PaymentEventLogRepository eventLogRepository;

    @Mock
    private PaymentEventPublisher eventPublisher;

    private EventEnvelope<OrderCreatedPayload> orderCreatedEvent() {
        return new EventEnvelope<>(
                UUID.randomUUID().toString(),
                "order.created",
                "corr-123",
                Instant.parse("2026-01-01T10:00:00Z"),
                new OrderCreatedPayload(ORDER_ID, CHECKOUT_ID, USER_ID, AMOUNT));
    }

    private PaymentProcessor processor(PaymentMode mode, String rejectReason) {
        return new PaymentProcessor(
                new PaymentProperties(mode, rejectReason), paymentRepository, eventLogRepository, eventPublisher);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void approveModeStoresApprovedPaymentAndPublishesPaymentApproved() {
        when(paymentRepository.findByOrderId(ORDER_ID)).thenReturn(Optional.empty());
        when(paymentRepository.saveAndFlush(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Payment result = processor(PaymentMode.APPROVE, "not used").processOrderCreated(orderCreatedEvent());

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(result.getReason()).isNull();
        assertThat(result.getAmount()).isEqualByComparingTo("2599.80");
        assertThat(result.getOrderId()).isEqualTo(ORDER_ID);

        ArgumentCaptor<Payment> paymentCaptor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository).saveAndFlush(paymentCaptor.capture());
        assertThat(paymentCaptor.getValue().getStatus()).isEqualTo(PaymentStatus.APPROVED);

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(eventPublisher).publish(
                eq(PaymentEventPublisher.PAYMENT_APPROVED_TOPIC), eq(ORDER_ID.toString()), envelopeCaptor.capture());

        EventEnvelope<?> envelope = envelopeCaptor.getValue();
        assertThat(envelope.eventType()).isEqualTo("payment.approved");
        assertThat(envelope.correlationId()).isEqualTo("corr-123");
        assertThat(envelope.eventId()).isNotBlank();
        assertThat(envelope.payload()).isInstanceOf(PaymentApprovedPayload.class);
        PaymentApprovedPayload payload = (PaymentApprovedPayload) envelope.payload();
        assertThat(payload.paymentId()).isEqualTo(result.getId());
        assertThat(payload.orderId()).isEqualTo(ORDER_ID);
        assertThat(payload.checkoutId()).isEqualTo(CHECKOUT_ID);
        assertThat(payload.userId()).isEqualTo(USER_ID);
        assertThat(payload.amount()).isEqualByComparingTo("2599.80");
        assertThat(payload.status()).isEqualTo("APPROVED");

        ArgumentCaptor<PaymentEventLog> logCaptor = ArgumentCaptor.forClass(PaymentEventLog.class);
        verify(eventLogRepository).save(logCaptor.capture());
        assertThat(logCaptor.getValue().getAction()).isEqualTo("APPROVED");
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void rejectModeRejectsAllNewOrdersWithConfiguredReason() {
        when(paymentRepository.findByOrderId(ORDER_ID)).thenReturn(Optional.empty());
        when(paymentRepository.saveAndFlush(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Payment result = processor(PaymentMode.REJECT, "Insufficient funds (demo)")
                .processOrderCreated(orderCreatedEvent());

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.REJECTED);
        assertThat(result.getReason()).isEqualTo("Insufficient funds (demo)");

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(eventPublisher).publish(
                eq(PaymentEventPublisher.PAYMENT_REJECTED_TOPIC), eq(ORDER_ID.toString()), envelopeCaptor.capture());

        EventEnvelope<?> envelope = envelopeCaptor.getValue();
        assertThat(envelope.eventType()).isEqualTo("payment.rejected");
        assertThat(envelope.payload()).isInstanceOf(PaymentRejectedPayload.class);
        PaymentRejectedPayload payload = (PaymentRejectedPayload) envelope.payload();
        assertThat(payload.paymentId()).isEqualTo(result.getId());
        assertThat(payload.orderId()).isEqualTo(ORDER_ID);
        assertThat(payload.status()).isEqualTo("REJECTED");
        assertThat(payload.reason()).isEqualTo("Insufficient funds (demo)");

        ArgumentCaptor<PaymentEventLog> logCaptor = ArgumentCaptor.forClass(PaymentEventLog.class);
        verify(eventLogRepository).save(logCaptor.capture());
        assertThat(logCaptor.getValue().getAction()).isEqualTo("REJECTED");
    }

    @Test
    void duplicateOrderIdIsIdempotentAndDoesNotPublishAgain() {
        Payment existing = new Payment(
                UUID.randomUUID(), ORDER_ID, CHECKOUT_ID, USER_ID, AMOUNT, PaymentStatus.APPROVED, null, Instant.now());
        when(paymentRepository.findByOrderId(ORDER_ID)).thenReturn(Optional.of(existing));

        Payment result = processor(PaymentMode.APPROVE, "not used").processOrderCreated(orderCreatedEvent());

        assertThat(result).isSameAs(existing);
        verify(paymentRepository, never()).saveAndFlush(any(Payment.class));
        verifyNoInteractions(eventPublisher);

        ArgumentCaptor<PaymentEventLog> logCaptor = ArgumentCaptor.forClass(PaymentEventLog.class);
        verify(eventLogRepository).save(logCaptor.capture());
        assertThat(logCaptor.getValue().getAction()).isEqualTo("DUPLICATE_IGNORED");
        assertThat(logCaptor.getValue().getOrderId()).isEqualTo(ORDER_ID);
    }

    @Test
    void invalidPayloadThrowsInvalidEventExceptionWithoutSideEffects() {
        EventEnvelope<OrderCreatedPayload> invalid = new EventEnvelope<>(
                UUID.randomUUID().toString(), "order.created", "corr-1", Instant.now(),
                new OrderCreatedPayload(ORDER_ID, CHECKOUT_ID, "", AMOUNT));

        assertThatThrownBy(() -> processor(PaymentMode.APPROVE, "not used").processOrderCreated(invalid))
                .isInstanceOf(InvalidEventException.class);
        verifyNoInteractions(paymentRepository, eventLogRepository, eventPublisher);
    }
}
