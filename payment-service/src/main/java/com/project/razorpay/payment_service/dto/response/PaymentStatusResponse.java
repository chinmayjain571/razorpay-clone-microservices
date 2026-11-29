package com.project.razorpay.payment_service.dto.response;

import com.project.razorpay.common_lib.enums.PaymentStatus;

import java.util.UUID;

public record PaymentStatusResponse(UUID paymentId, UUID orderId, PaymentStatus status) {
}
