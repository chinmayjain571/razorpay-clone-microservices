package com.project.razorpay.payment_service.dto.response;

import com.project.razorpay.common_lib.enums.RefundStatus;

public record BankRefundResultResponse(RefundStatus status) {}
