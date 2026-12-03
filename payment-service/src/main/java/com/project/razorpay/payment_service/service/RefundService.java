package com.project.razorpay.payment_service.service;

import com.project.razorpay.common_lib.enums.RefundStatus;
import com.project.razorpay.payment_service.dto.request.BankRefundResultRequest;
import com.project.razorpay.payment_service.dto.request.RefundRequest;
import com.project.razorpay.payment_service.dto.response.RefundResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

public interface RefundService {
    RefundResponse requestRefund(UUID merchantId, UUID paymentId, RefundRequest request, String idempotencyKey);

    RefundResponse getById(UUID merchantId, UUID paymentId, UUID refundId);

    Page<RefundResponse> listByPayment(UUID merchantId, UUID paymentId, Pageable pageable);

    RefundResponse retryInitiation(UUID refundId);

    RefundStatus resolveRefund(UUID paymentId, UUID refundId, BankRefundResultRequest result);
}
