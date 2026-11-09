package com.project.razorpay.operations_service.repository;

import com.project.razorpay.common_lib.enums.SettlementStatus;
import com.project.razorpay.operations_service.entity.RefundSettlementAdjustment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface RefundSettlementAdjustmentRepository extends JpaRepository<RefundSettlementAdjustment, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select adjustment
            from RefundSettlementAdjustment adjustment
            where adjustment.merchantId = :merchantId
              and adjustment.amount.currency = :currency
              and exists (
                  select settlementPayment.id.paymentId
                  from SettlementPayment settlementPayment
                  where settlementPayment.id.paymentId = adjustment.paymentId
                    and settlementPayment.settlement.status = :paidStatus
              )
            order by adjustment.createdAt, adjustment.refundId
            """)
    List<RefundSettlementAdjustment> findForSettledPaymentsForUpdate(
            @Param("merchantId") UUID merchantId,
            @Param("currency") String currency,
            @Param("paidStatus") SettlementStatus paidStatus);
}
