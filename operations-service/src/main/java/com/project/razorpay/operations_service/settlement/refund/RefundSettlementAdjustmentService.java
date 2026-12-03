package com.project.razorpay.operations_service.settlement.refund;

import com.project.razorpay.common_lib.entity.Money;
import com.project.razorpay.common_lib.enums.SettlementStatus;
import com.project.razorpay.operations_service.entity.RefundSettlementAdjustment;
import com.project.razorpay.operations_service.entity.RefundSettlementAllocation;
import com.project.razorpay.operations_service.entity.Settlement;
import com.project.razorpay.operations_service.repository.RefundSettlementAdjustmentRepository;
import com.project.razorpay.operations_service.repository.RefundSettlementAllocationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RefundSettlementAdjustmentService {

    private final RefundSettlementAdjustmentRepository adjustmentRepository;
    private final RefundSettlementAllocationRepository allocationRepository;

    @Transactional
    public void record(UUID refundId, UUID paymentId, UUID merchantId, Money amount) {
        if (amount.getAmountUnits() <= 0 || amount.getCurrency() == null || amount.getCurrency().isBlank()) {
            throw new IllegalArgumentException("Refund adjustment must have a positive amount and currency");
        }
        if (adjustmentRepository.existsById(refundId)) {
            return;
        }
        // The refund ID is the primary key: replayed Kafka events cannot create another debit.
        adjustmentRepository.save(RefundSettlementAdjustment.builder()
                .refundId(refundId)
                .paymentId(paymentId)
                .merchantId(merchantId)
                .amount(amount)
                .build());
    }

    @Transactional
    public Money reserveForSettlement(Settlement settlement, Money available) {
        if (available.getAmountUnits() <= 0) {
            return Money.of(0, available.getCurrency());
        }
        int remaining = available.getAmountUnits();
        for (RefundSettlementAdjustment adjustment : adjustmentRepository.findForSettledPaymentsForUpdate(
                settlement.getMerchantId(), available.getCurrency(), SettlementStatus.PROCESSED)) {
            long alreadyReservedUnits = allocationRepository.sumReservedUnits(
                    adjustment.getRefundId(), SettlementStatus.FAILED);
            long outstandingUnits = adjustment.getAmount().getAmountUnits() - alreadyReservedUnits;
            // Skip fully reserved refunds here instead of using a nested SUM in the query.
            if (outstandingUnits <= 0) {
                continue;
            }
            int deduction = (int) Math.min(outstandingUnits, remaining);
            allocationRepository.save(RefundSettlementAllocation.builder()
                    .adjustment(adjustment)
                    .settlement(settlement)
                    .amount(Money.of(deduction, available.getCurrency()))
                    .build());
            remaining -= deduction;
            if (remaining == 0) {
                break;
            }
        }
        return Money.of(available.getAmountUnits() - remaining, available.getCurrency());
    }
}
