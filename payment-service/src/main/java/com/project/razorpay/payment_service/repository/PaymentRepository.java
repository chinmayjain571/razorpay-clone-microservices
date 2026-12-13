package com.project.razorpay.payment_service.repository;

import com.project.razorpay.common_lib.enums.PaymentStatus;
import com.project.razorpay.payment_service.entity.OrderRecord;
import com.project.razorpay.payment_service.entity.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, UUID> {
    List<Payment> findByOrder_Id(OrderRecord order);

    Optional<Payment> findByIdAndMerchantId(UUID paymentId, UUID merchantId);

    @Query("""
            select p.status from Payment p
            where p.id = :paymentId and p.order.id = :orderId and p.merchantId = :merchantId
            """)
    Optional<PaymentStatus> findStatusByIdAndOrderIdAndMerchantId(UUID paymentId, UUID orderId, UUID merchantId);

    @Query("select p.order.id from Payment p where p.id = :paymentId and p.merchantId = :merchantId")
    Optional<UUID> findOrderIdByIdAndMerchantId(UUID paymentId, UUID merchantId);

    @Query("select p.order.id from Payment p where p.id = :paymentId")
    Optional<UUID> findOrderIdById(UUID paymentId);

    List<Payment> findAllByOrder_IdAndMerchantId(UUID orderId, UUID merchantId);

    boolean existsByOrder_IdAndCapturedAtIsNotNull(UUID orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :paymentId and p.merchantId = :merchantId")
    Optional<Payment> findByIdAndMerchantIdForUpdate(UUID paymentId, UUID merchantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :paymentId")
    Optional<Payment> findByIdForUpdate(UUID paymentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select p from Payment p
            where p.merchantId = :merchantId and p.status = :paymentStatus and p.settledAt is null
              and not exists (select r.id from Refund r where r.payment = p
                  and r.status in (com.project.razorpay.common_lib.enums.RefundStatus.PENDING,
                                   com.project.razorpay.common_lib.enums.RefundStatus.PROCESSING))
            order by p.id
            """)
    List<Payment> findByMerchantIdAndStatusForUpdate(UUID merchantId, PaymentStatus paymentStatus);

    Optional<Payment> findByMerchantIdAndIdempotencyKey(UUID merchantId, String idempotencyKey);
}
