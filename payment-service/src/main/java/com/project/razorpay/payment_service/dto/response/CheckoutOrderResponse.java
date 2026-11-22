package com.project.razorpay.payment_service.dto.response;

import com.project.razorpay.common_lib.entity.Money;
import com.project.razorpay.common_lib.enums.OrderStatus;

import java.time.LocalDateTime;
import java.util.UUID;

public record CheckoutOrderResponse(
        UUID orderId,
        String receipt,
        Money amount,
        OrderStatus status,
        LocalDateTime expiresAt
) {
}
