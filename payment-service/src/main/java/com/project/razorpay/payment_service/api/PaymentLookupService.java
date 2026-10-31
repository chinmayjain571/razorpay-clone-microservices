package com.project.razorpay.payment_service.api;

import com.project.razorpay.payment_service.entity.Payment;

import java.util.List;
import java.util.UUID;

public interface PaymentLookupService {
    List<Payment> findCapturedPaymentsForUpdate(UUID merchantId);
}
