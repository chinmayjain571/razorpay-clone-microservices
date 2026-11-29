package com.project.razorpay.payment_service.dto.response;

import com.project.razorpay.common_lib.enums.PaymentStatus;

public record BankAuthorizationResultResponse(
        PaymentStatus status
) {
}
