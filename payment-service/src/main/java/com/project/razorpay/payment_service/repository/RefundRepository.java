package com.project.razorpay.payment_service.repository;

import com.project.razorpay.common_lib.enums.RefundStatus;
import com.project.razorpay.payment_service.entity.Refund;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RefundRepository extends JpaRepository<Refund, UUID> {
    Optional<Refund> findByMerchantIdAndIdempotencyKey(UUID merchantId, String idempotencyKey);

    Optional<Refund> findFirstByPayment_IdAndStatusIn(UUID paymentId, Collection<RefundStatus> statuses);

    Optional<Refund> findByIdAndPayment_IdAndMerchantId(UUID refundId, UUID paymentId, UUID merchantId);

    Page<Refund> findByPayment_IdAndMerchantId(UUID paymentId, UUID merchantId, Pageable pageable);

    @EntityGraph(attributePaths = "payment")
    List<Refund> findByStatusOrderByCreatedAtAsc(RefundStatus status, Pageable pageable);

    @Query("select r.payment.id from Refund r where r.id = :refundId")
    Optional<UUID> findPaymentIdById(UUID refundId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Refund r where r.id = :refundId")
    Optional<Refund> findByIdForUpdate(UUID refundId);
}
