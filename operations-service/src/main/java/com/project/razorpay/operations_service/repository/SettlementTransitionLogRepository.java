package com.project.razorpay.operations_service.repository;

import com.project.razorpay.operations_service.entity.SettlementTransitionLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface SettlementTransitionLogRepository extends JpaRepository<SettlementTransitionLog, UUID> {
}
