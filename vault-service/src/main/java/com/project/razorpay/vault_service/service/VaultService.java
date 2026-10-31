package com.project.razorpay.vault_service.service;

import com.project.razorpay.common_lib.entity.Money;
import com.project.razorpay.payment_service.processor.dto.PaymentProcessorResponse;
import com.project.razorpay.vault_service.dto.request.TokenizeRequest;
import com.project.razorpay.vault_service.dto.response.TokenizeResponse;

import java.util.Map;
import java.util.UUID;

public interface VaultService {
    TokenizeResponse tokenize(TokenizeRequest request, UUID merchantId);

    PaymentProcessorResponse charge(UUID paymentId, String token, Money amount, Map<String, Object> methodDetails);
}
