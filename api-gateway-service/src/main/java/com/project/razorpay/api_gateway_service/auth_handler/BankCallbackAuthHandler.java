package com.project.razorpay.api_gateway_service.auth_handler;

import com.project.razorpay.api_gateway_service.dto.AuthScheme;
import com.project.razorpay.api_gateway_service.exception.GatewayAuthenticationException;
import com.project.razorpay.api_gateway_service.security.HeaderAugmentingRequestWrapper;
import com.project.razorpay.common_lib.web.MerchantContextFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

@Component
public class BankCallbackAuthHandler {

    private static final String ALGORITHM = "HmacSHA256";
    private static final String TIMESTAMP_HEADER = "X-Mock-Bank-Timestamp";
    private static final String REQUEST_ID_HEADER = "X-Mock-Bank-Request-Id";
    private static final String SIGNATURE_HEADER = "X-Mock-Bank-Signature";
    private static final int MAX_BODY_BYTES = 16 * 1024;
    private static final long MAX_AGE_SECONDS = 300;
    private static final long CLOCK_SKEW_SECONDS = 30;
    private static final Duration REQUEST_ID_TTL = Duration.ofSeconds(MAX_AGE_SECONDS + CLOCK_SKEW_SECONDS + 1);
    private static final String REPLAY_KEY_PREFIX = "gateway:bank-callback:request:";

    private final byte[] expectedKey;
    private final SecretKeySpec signingKey;
    private final StringRedisTemplate redis;

    public BankCallbackAuthHandler(
            @Value("${MOCK_BANK_CALLBACK_API_KEY:}") String key,
            @Value("${MOCK_BANK_CALLBACK_SIGNING_SECRET:}") String signingSecret,
            StringRedisTemplate redis
    ) {
        expectedKey = key.isBlank() ? new byte[0] : key.getBytes(StandardCharsets.UTF_8);
        signingKey = signingSecret.isBlank() ? null
                : new SecretKeySpec(signingSecret.getBytes(StandardCharsets.UTF_8), ALGORITHM);
        this.redis = redis;
    }

    public Map<String, String> authenticate(HeaderAugmentingRequestWrapper request, String authorization)
            throws IOException {
        String providedKey = authorization.substring(AuthScheme.BANK_CALLBACK.prefix().length());
        if (expectedKey.length == 0
                || !MessageDigest.isEqual(expectedKey, providedKey.getBytes(StandardCharsets.UTF_8))) {
            throw new GatewayAuthenticationException("Invalid bank callback credentials");
        }
        verifySignature(request);

        // Payment Service finds the merchant and handles retries from the saved payment.
        request.removeHeader(HttpHeaders.AUTHORIZATION);
        request.removeHeader(MerchantContextFilter.MERCHANT_ID_HEADER);
        request.removeHeader(MerchantContextFilter.KEY_ID_HEADER);
        request.removeHeader("X-Idempotency-Key");
        request.removeHeader(TIMESTAMP_HEADER);
        request.removeHeader(REQUEST_ID_HEADER);
        request.removeHeader(SIGNATURE_HEADER);
        return Map.of();
    }

    private void verifySignature(HeaderAugmentingRequestWrapper request) throws IOException {
        if (signingKey == null) {
            throw verificationUnavailable();
        }

        String timestampHeader = request.getHeader(TIMESTAMP_HEADER);
        String requestIdHeader = request.getHeader(REQUEST_ID_HEADER);
        String signatureHeader = request.getHeader(SIGNATURE_HEADER);
        if (timestampHeader == null || requestIdHeader == null || requestIdHeader.length() != 36
                || signatureHeader == null || signatureHeader.length() != 64) {
            throw invalidSignature();
        }

        long timestamp;
        UUID requestId;
        byte[] signature;
        try {
            timestamp = Long.parseLong(timestampHeader);
            requestId = UUID.fromString(requestIdHeader);
            signature = HexFormat.of().parseHex(signatureHeader);
        } catch (IllegalArgumentException ex) {
            throw invalidSignature();
        }

        // Cache the exact JSON bytes so the Gateway can forward them after verification.
        byte[] body = request.cacheBody(MAX_BODY_BYTES);
        if (body.length > MAX_BODY_BYTES) {
            throw new GatewayAuthenticationException(HttpStatus.CONTENT_TOO_LARGE, "BANK_CALLBACK_TOO_LARGE",
                    "Bank callback body is too large");
        }
        long now = Instant.now().getEpochSecond();
        if (timestamp < now - MAX_AGE_SECONDS || timestamp > now + CLOCK_SKEW_SECONDS) {
            throw invalidSignature();
        }

        String prefix = request.getMethod() + "\n" + request.getRequestURI() + "\n"
                + timestampHeader + "\n" + requestIdHeader + "\n";
        if (!MessageDigest.isEqual(calculateSignature(prefix, body), signature)) {
            throw invalidSignature();
        }
        claimRequestId(requestId);
    }

    private byte[] calculateSignature(String prefix, byte[] body) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(signingKey);
            mac.update(prefix.getBytes(StandardCharsets.UTF_8));
            return mac.doFinal(body);
        } catch (GeneralSecurityException ex) {
            throw verificationUnavailable();
        }
    }

    // Save the verified request ID in Redis. If the ID already exists, reject the repeated callback.
    private void claimRequestId(UUID requestId) {
        Boolean claimed;
        try {
            claimed = redis.opsForValue().setIfAbsent(REPLAY_KEY_PREFIX + requestId, "1", REQUEST_ID_TTL);
        } catch (DataAccessException ex) {
            throw verificationUnavailable();
        }
        if (claimed == null) {
            throw verificationUnavailable();
        }
        if (!claimed) {
            throw invalidSignature();
        }
    }

    private static GatewayAuthenticationException invalidSignature() {
        return new GatewayAuthenticationException("Invalid bank callback signature");
    }

    private static GatewayAuthenticationException verificationUnavailable() {
        return new GatewayAuthenticationException(HttpStatus.SERVICE_UNAVAILABLE, "BANK_CALLBACK_AUTH_UNAVAILABLE",
                "Bank callback verification is unavailable");
    }
}
