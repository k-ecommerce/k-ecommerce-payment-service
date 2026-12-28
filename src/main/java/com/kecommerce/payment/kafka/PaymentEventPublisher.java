package com.kecommerce.payment.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kecommerce.payment.contract.EventEnvelope;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Component
public class PaymentEventPublisher {

    public static final String PAYMENT_APPROVED_TOPIC = "payment.approved";
    public static final String PAYMENT_REJECTED_TOPIC = "payment.rejected";
    private static final long SEND_TIMEOUT_SECONDS = 5;

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    public PaymentEventPublisher(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    public void publish(String topic, String key, EventEnvelope<?> envelope) {
        String json;
        try {
            json = objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new EventPublishException("Could not serialize " + topic + " event", ex);
        }
        try {
            kafkaTemplate.send(topic, key, json).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new EventPublishException("Interrupted while publishing " + topic + " event", ex);
        } catch (Exception ex) {
            throw new EventPublishException("Could not publish " + topic + " event to Kafka", ex);
        }
    }
}
