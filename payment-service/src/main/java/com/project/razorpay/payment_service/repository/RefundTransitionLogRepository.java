package com.project.razorpay.payment_service.repository;

import com.project.razorpay.payment_service.entity.RefundTransitionLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface RefundTransitionLogRepository extends JpaRepository<RefundTransitionLog, UUID> {
}
