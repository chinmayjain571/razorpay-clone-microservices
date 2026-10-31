package com.project.razorpay.operations_service.repository;

import com.project.razorpay.common_lib.enums.SettlementStatus;
import com.project.razorpay.operations_service.entity.SettlementPayment;
import com.project.razorpay.operations_service.entity.SettlementPaymentId;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface SettlementPaymentRepository extends JpaRepository<SettlementPayment, SettlementPaymentId> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select sp from SettlementPayment sp join fetch sp.payment where sp.settlement.id = :settlementId")
    List<SettlementPayment> findAllWithPaymentBySettlementId(@Param("settlementId") UUID settlementId);

    @Query("""
            select distinct sp.payment.id
            from SettlementPayment sp
            where sp.payment.id in :paymentIds
              and sp.settlement.status <> :failedStatus
            """)
    Set<UUID> findPaymentIdsLinkedToNonFailedSettlement(
            @Param("paymentIds") Collection<UUID> paymentIds,
            @Param("failedStatus") SettlementStatus failedStatus
    );
}
