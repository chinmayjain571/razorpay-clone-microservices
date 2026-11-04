package com.project.razorpay.payment_service.processor;

import com.project.razorpay.common_lib.dto.PaymentProcessorRequest;
import com.project.razorpay.common_lib.dto.PaymentProcessorResponse;

import java.util.concurrent.CompletableFuture;

public interface PaymentProcessor {
    CompletableFuture<PaymentProcessorResponse> charge(PaymentProcessorRequest request);
}
