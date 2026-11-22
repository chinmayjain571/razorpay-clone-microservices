package com.project.razorpay.payment_service.service;

import com.project.razorpay.payment_service.entity.OrderRecord;

import java.time.Instant;
import java.util.UUID;

public interface CheckoutCodeService {
    String issue(UUID merchantId, UUID orderId);

    IssuedCode issue(OrderRecord order);

    record IssuedCode(String checkoutCode, Instant expiresAt) {}
}
