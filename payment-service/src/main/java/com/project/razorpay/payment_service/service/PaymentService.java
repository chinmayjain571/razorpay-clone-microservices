package com.project.razorpay.payment_service.service;

import com.project.razorpay.common_lib.enums.PaymentStatus;
import com.project.razorpay.payment_service.dto.request.PaymentInitRequest;
import com.project.razorpay.payment_service.dto.response.PaymentResponse;
import com.project.razorpay.payment_service.dto.response.PaymentStatusResponse;

import java.util.UUID;

public interface PaymentService {
    PaymentResponse initiate(UUID merchantId, PaymentInitRequest request, String idempotencyKey);

    PaymentStatusResponse getStatus(UUID merchantId, UUID paymentId, UUID orderId);

    PaymentResponse capture(UUID merchantId, UUID paymentId);

    PaymentStatus resolveAuthorization(UUID paymentId, UUID sessionId, boolean approved, String bankReference,
                                       String errorCode, String errorDescription);
}
