package com.kecommerce.payment.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kecommerce.payment.contract.EventEnvelope;
import com.kecommerce.payment.contract.OrderCreatedPayload;
import com.kecommerce.payment.service.InvalidEventException;
import com.kecommerce.payment.service.PaymentProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class OrderCreatedListener {

    public static final String ORDER_CREATED_TOPIC = "order.created";
    private static final Logger log = LoggerFactory.getLogger(OrderCreatedListener.class);

    private final ObjectMapper objectMapper;
    private final PaymentProcessor paymentProcessor;

    public OrderCreatedListener(ObjectMapper objectMapper, PaymentProcessor paymentProcessor) {
        this.objectMapper = objectMapper;
        this.paymentProcessor = paymentProcessor;
    }

    @KafkaListener(topics = ORDER_CREATED_TOPIC, groupId = "${spring.kafka.consumer.group-id}")
    public void onOrderCreated(String message) {
        EventEnvelope<JsonNode> raw;
        try {
            raw = objectMapper.readValue(message, new TypeReference<EventEnvelope<JsonNode>>() {
            });
        } catch (JsonProcessingException ex) {
            log.error("Ignoring malformed Kafka message on topic {}: {}", ORDER_CREATED_TOPIC, message, ex);
            return;
        }

        if (!ORDER_CREATED_TOPIC.equals(raw.eventType())) {
            log.warn("Ignoring unexpected eventType '{}' on topic {}", raw.eventType(), ORDER_CREATED_TOPIC);
            return;
        }

        OrderCreatedPayload payload;
        try {
            payload = objectMapper.treeToValue(raw.payload(), OrderCreatedPayload.class);
        } catch (JsonProcessingException | IllegalArgumentException ex) {
            log.error("Ignoring order.created event with invalid payload, eventId={}", raw.eventId(), ex);
            return;
        }

        EventEnvelope<OrderCreatedPayload> envelope = new EventEnvelope<>(
                raw.eventId(), raw.eventType(), raw.correlationId(), raw.timestamp(), payload);
        try {
            paymentProcessor.processOrderCreated(envelope);
        } catch (InvalidEventException ex) {
            log.error("Ignoring invalid order.created event, eventId={}: {}", raw.eventId(), ex.getMessage());
        }
    }
}
