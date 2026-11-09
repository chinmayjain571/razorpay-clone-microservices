package com.project.razorpay.payment_service.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.project.razorpay.common_lib.entity.Money;
import com.project.razorpay.common_lib.enums.RefundReason;
import com.project.razorpay.common_lib.enums.RefundStatus;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record RefundResponse(
        UUID id,
        UUID paymentId,
        UUID merchantId,
        Money amount,
        RefundStatus status,
        RefundReason reason,
        String processorReference,
        String bankReference,
        String errorCode,
        String errorDescription,
        Map<String, Object> notes,
        LocalDateTime processingAt,
        LocalDateTime processedAt,
        LocalDateTime failedAt,
        LocalDateTime createdAt
) {
}
