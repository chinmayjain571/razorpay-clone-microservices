package com.project.razorpay.api_gateway_service.auth_handler;

import com.project.razorpay.api_gateway_service.exception.GatewayAuthenticationException;
import com.project.razorpay.common_lib.web.MerchantContextFilter;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@RequiredArgsConstructor
public class JwtAuthHandler {

    private final JwtVerifier jwtVerifier;

    public Map<String, String> authenticate(String token) {
        Claims claims;
        try {
            claims = jwtVerifier.verify(token);
        } catch (Exception e) {
            throw new GatewayAuthenticationException("Invalid or expired token");
        }

        return Map.of(
                MerchantContextFilter.MERCHANT_ID_HEADER, jwtVerifier.extractMerchantId(claims),
                "X-User-Role", jwtVerifier.extractRole(claims)
        );
    }
}
