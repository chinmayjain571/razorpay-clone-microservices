package com.project.razorpay.operations_service.repository;

import com.project.razorpay.common_lib.enums.SettlementStatus;
import com.project.razorpay.operations_service.entity.RefundSettlementAllocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface RefundSettlementAllocationRepository extends JpaRepository<RefundSettlementAllocation, UUID> {

    @Query("""
            select coalesce(sum(allocation.amount.amountUnits), 0)
            from RefundSettlementAllocation allocation
            where allocation.adjustment.refundId = :refundId
              and allocation.settlement.status <> :failedStatus
            """)
    long sumReservedUnits(@Param("refundId") UUID refundId,
                          @Param("failedStatus") SettlementStatus failedStatus);
}
