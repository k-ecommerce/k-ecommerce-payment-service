package com.kecommerce.payment.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_event_logs")
public class PaymentEventLog {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "event_id", length = 64)
    private String eventId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "order_id")
    private UUID orderId;

    @Column(nullable = false, length = 32)
    private String action;

    @Column(length = 2000)
    private String detail;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PaymentEventLog() {
        // Required by JPA.
    }

    private PaymentEventLog(UUID id, String eventId, String eventType, UUID orderId,
                            String action, String detail, Instant createdAt) {
        this.id = id;
        this.eventId = eventId;
        this.eventType = eventType;
        this.orderId = orderId;
        this.action = action;
        this.detail = detail;
        this.createdAt = createdAt;
    }

    public static PaymentEventLog of(String eventId, String eventType, UUID orderId, String action, String detail) {
        return new PaymentEventLog(UUID.randomUUID(), eventId, eventType, orderId, action, detail, Instant.now());
    }

    public UUID getId() {
        return id;
    }

    public String getEventId() {
        return eventId;
    }

    public String getEventType() {
        return eventType;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public String getAction() {
        return action;
    }

    public String getDetail() {
        return detail;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
