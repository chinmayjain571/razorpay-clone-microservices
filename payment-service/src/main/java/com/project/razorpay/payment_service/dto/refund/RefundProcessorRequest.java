package com.project.razorpay.payment_service.dto.refund;

import com.project.razorpay.common_lib.entity.Money;
import com.project.razorpay.common_lib.enums.PaymentMethod;

import java.util.UUID;

public record RefundProcessorRequest(
        UUID refundId,
        UUID paymentId,
        String originalBankReference,
        String originalProcessorReference,
        Money amount,
        PaymentMethod method
) {
}
