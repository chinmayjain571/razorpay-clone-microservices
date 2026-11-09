package com.project.razorpay.payment_service.repository;

import com.project.razorpay.common_lib.enums.PaymentStatus;
import com.project.razorpay.payment_service.entity.OrderRecord;
import com.project.razorpay.payment_service.entity.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, UUID> {
    List<Payment> findByOrder_Id(OrderRecord order);

    Optional<Payment> findByIdAndMerchantId(UUID paymentId, UUID merchantId);

    @Query("select p.order.id from Payment p where p.id = :paymentId and p.merchantId = :merchantId")
    Optional<UUID> findOrderIdByIdAndMerchantId(UUID paymentId, UUID merchantId);

    @Query("select p.order.id from Payment p where p.id = :paymentId")
    Optional<UUID> findOrderIdById(UUID paymentId);

    List<Payment> findAllByOrder_IdAndMerchantId(UUID orderId, UUID merchantId);

    List<Payment> findByStatusAndCreatedAtBefore(PaymentStatus paymentStatus, LocalDateTime globalWindow);

    @Query("""
            select payment from Payment payment
            where payment.status = :status
              and payment.createdAt < :createdBefore
              and payment.processorReference is not null
              and payment.processorReference <> ''
            order by payment.createdAt, payment.id
            """)
    List<Payment> findReadyForAuthorizationCallback(PaymentStatus status,
                                                   LocalDateTime createdBefore,
                                                   Pageable pageable);

    @Query("""
            select payment from Payment payment
            where payment.status = :status
              and payment.createdAt < :createdBefore
              and payment.processorReference is not null
              and payment.processorReference <> ''
              and (payment.createdAt > :afterCreatedAt
                   or (payment.createdAt = :afterCreatedAt and payment.id > :afterPaymentId))
            order by payment.createdAt, payment.id
            """)
    List<Payment> findReadyForAuthorizationCallbackAfter(PaymentStatus status,
                                                        LocalDateTime createdBefore,
                                                        LocalDateTime afterCreatedAt,
                                                        UUID afterPaymentId,
                                                        Pageable pageable);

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
