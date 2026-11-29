package com.project.razorpay.api_gateway_service.auth_handler;

import com.project.razorpay.api_gateway_service.dto.AuthScheme;
import com.project.razorpay.api_gateway_service.exception.GatewayAuthenticationException;
import com.project.razorpay.api_gateway_service.security.HeaderAugmentingRequestWrapper;
import com.project.razorpay.common_lib.web.MerchantContextFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

@Component
public class BankCallbackAuthHandler {

    private final byte[] expectedKey;

    public BankCallbackAuthHandler(@Value("${MOCK_BANK_CALLBACK_API_KEY:}") String key) {
        expectedKey = key.isBlank() ? new byte[0] : key.getBytes(StandardCharsets.UTF_8);
    }

    public Map<String, String> authenticate(HeaderAugmentingRequestWrapper request, String authorization) {
        String providedKey = authorization.substring(AuthScheme.BANK_CALLBACK.prefix().length());
        if (expectedKey.length == 0
                || !MessageDigest.isEqual(expectedKey, providedKey.getBytes(StandardCharsets.UTF_8))) {
            throw new GatewayAuthenticationException("Invalid bank callback credentials");
        }

        // Payment Service finds the merchant and handles retries from the saved payment.
        request.removeHeader(HttpHeaders.AUTHORIZATION);
        request.removeHeader(MerchantContextFilter.MERCHANT_ID_HEADER);
        request.removeHeader(MerchantContextFilter.KEY_ID_HEADER);
        request.removeHeader("X-Idempotency-Key");
        return Map.of();
    }
}
