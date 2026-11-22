package com.project.razorpay.payment_service.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.project.razorpay.common_lib.entity.Money;
import com.project.razorpay.common_lib.enums.OrderStatus;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        UUID merchantId,
        UUID customerId,
        String receipt,
        Money amount,
        OrderStatus status,
        Integer attempts,
        Map<String, Object> notes,
        LocalDateTime expiresAt,
        LocalDateTime createdAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) String checkoutCode,
        @JsonInclude(JsonInclude.Include.NON_NULL) Instant checkoutCodeExpiresAt
) {
}
