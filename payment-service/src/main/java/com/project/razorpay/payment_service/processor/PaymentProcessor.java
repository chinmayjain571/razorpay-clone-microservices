package com.project.razorpay.payment_service.processor;

import com.project.razorpay.payment_service.processor.dto.PaymentProcessorRequest;
import com.project.razorpay.payment_service.processor.dto.PaymentProcessorResponse;

public interface PaymentProcessor {
    PaymentProcessorResponse charge(PaymentProcessorRequest request);
}
