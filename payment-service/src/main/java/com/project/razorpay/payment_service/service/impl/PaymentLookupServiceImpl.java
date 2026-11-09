package com.project.razorpay.payment_service.service.impl;

import com.project.razorpay.common_lib.dto.PaymentSettlementView;
import com.project.razorpay.common_lib.enums.PaymentStatus;
import com.project.razorpay.common_lib.exception.ResourceNotFoundException;
import com.project.razorpay.payment_service.service.PaymentLookupService;
import com.project.razorpay.payment_service.entity.Payment;
import com.project.razorpay.payment_service.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentLookupServiceImpl  implements PaymentLookupService {

    private final PaymentRepository paymentRepository;

    @Override
    @Transactional
    public List<PaymentSettlementView> findUnsettledCapturedPayments(UUID merchantId) {
        List<Payment> paymentList = paymentRepository
                .findByMerchantIdAndStatusForUpdate(merchantId, PaymentStatus.CAPTURED);

        return paymentList.stream()
                .map(p -> new PaymentSettlementView(
                        p.getId(),
                        p.getAmount().getAmountUnits(),
                        0, // Full refunds and active refund reservations are excluded by the query.
                        p.getAmount().getCurrency()))
                .toList();
    }

    @Override
    @Transactional
    public void markSettled(List<UUID> paymentList) {
        LocalDateTime now = LocalDateTime.now();
        List<Payment> payments = paymentList.stream()
                .distinct()
                .sorted(Comparator.comparing(UUID::toString))
                .map(id -> paymentRepository.findByIdForUpdate(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Payment", id)))
                .toList();
        for (Payment payment : payments) {
            // A refund can complete while a bank settlement callback is in flight.
            // Record that payout without erasing the customer's refund status.
            if (payment.getStatus() == PaymentStatus.CAPTURED) {
                payment.setStatus(PaymentStatus.SETTLED);
            }
            if (payment.getSettledAt() == null) {
                payment.setSettledAt(now);
            }
        }
        paymentRepository.saveAll(payments);
    }
}
