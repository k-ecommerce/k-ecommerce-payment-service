package com.kecommerce.payment.repository;

import com.kecommerce.payment.domain.PaymentEventLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface PaymentEventLogRepository extends JpaRepository<PaymentEventLog, UUID> {
}
