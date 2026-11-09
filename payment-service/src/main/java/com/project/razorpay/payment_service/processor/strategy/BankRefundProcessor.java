package com.project.razorpay.payment_service.processor.strategy;

import com.project.razorpay.payment_service.dto.refund.RefundProcessorRequest;
import com.project.razorpay.payment_service.dto.refund.RefundProcessorResult;
import com.project.razorpay.payment_service.processor.RefundProcessor;
import org.springframework.stereotype.Component;

@Component
public class BankRefundProcessor implements RefundProcessor {

    @Override
    public RefundProcessorResult initiate(RefundProcessorRequest request) {
        if (request == null || request.refundId() == null || request.paymentId() == null
                || request.method() == null) {
            return new RefundProcessorResult.Failure(
                    "INVALID_REFUND_REQUEST", "Refund, original payment and payment method are required");
        }

        if (request.originalBankReference() == null || request.originalBankReference().isBlank()) {
            return new RefundProcessorResult.Failure(
                    "ORIGINAL_BANK_REFERENCE_REQUIRED", "The original payment bank reference is required");
        }

        if (request.amount() == null || request.amount().getAmountUnits() <= 0
                || request.amount().getCurrency() == null || request.amount().getCurrency().isBlank()) {
            return new RefundProcessorResult.Failure(
                    "INVALID_REFUND_AMOUNT", "Refund amount must be positive and have a currency");
        }

        // The simulator treats refundId as the bank idempotency key. Retrying this
        // operation returns the same registration reference, never another refund.
        return new RefundProcessorResult.Pending("REFUND_PROCESSOR_" + request.refundId());
    }
}
