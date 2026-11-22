package com.project.razorpay.api_gateway_service.security;

import com.project.razorpay.common_lib.checkout.CheckoutCodeStore;
import com.project.razorpay.common_lib.dto.CheckoutCodeBinding;
import com.project.razorpay.common_lib.enums.PaymentMethod;
import com.project.razorpay.common_lib.exception.RateLimitException;
import com.project.razorpay.common_lib.ratelimit.RateLimitResult;
import com.project.razorpay.common_lib.ratelimit.RateLimiter;
import com.project.razorpay.common_lib.web.MerchantContextFilter;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;

@Component
@RequiredArgsConstructor
public class CheckoutCodeAuthHandler {

    private static final String CHECKOUT_PREFIX = "Checkout ";
    private static final String IDEMPOTENCY_KEY = "X-Idempotency-Key";
    private static final String CHECKOUT_KEY_PREFIX = "checkout:";
    private static final PathPattern ORDER_PATH = PathPatternParser.defaultInstance.parse("/v1/orders/{orderId}");
    private static final PathPattern PAYMENT_INIT_PATH = PathPatternParser.defaultInstance.parse("/v1/payments");
    private static final int MAX_BODY_BYTES = 16 * 1024;
    private static final String INVALID_CODE_MESSAGE = "Invalid or expired checkout code";
    private final ObjectMapper objectMapper;
    private final CheckoutCodeStore checkoutCodeStore;
    private final RateLimiter rateLimiter;

    @Value("${app.rate-limit.use-case.checkout-code.requests-per-minute:60}")
    private int requestsPerMinute;

    public Map<String, String> authenticate(
            HeaderAugmentingRequestWrapper request, HttpServletResponse response, PathContainer path, String authHeader
    ) throws IOException {

        response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());

        String checkoutCode = authHeader.substring(CHECKOUT_PREFIX.length());
        CheckoutCodeBinding binding = findInRedis(checkoutCode);

        // Keep a separate bucket for each checkout without storing the raw code in Redis.
        RateLimitResult rateLimitResult;
        try {
            rateLimitResult = rateLimiter.check("checkout-code:" + sha256(checkoutCode), requestsPerMinute, 60);
        } catch (DataAccessException ex) {
            throw checkoutError(SERVICE_UNAVAILABLE, "Checkout rate limiting is temporarily unavailable");
        }
        if (!rateLimitResult.isAllowed()) {
            throw new RateLimitException("Too many requests", rateLimitResult.retryAfterSeconds());
        }
        response.setHeader("X-RateLimit-Limit", String.valueOf(requestsPerMinute));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(rateLimitResult.remaining()));

        request.removeHeader(HttpHeaders.AUTHORIZATION);
        request.removeHeader(MerchantContextFilter.KEY_ID_HEADER);

        if (PAYMENT_INIT_PATH.matches(path)) {
            return authenticatePaymentRequest(request, binding, checkoutCode);
        }

        if (ORDER_PATH.matches(path)) {
            return authenticateOrderRequest(path, binding);
        }

        return Map.of();
    }

    public Map<String, String> authenticatePaymentRequest(
            HeaderAugmentingRequestWrapper request, CheckoutCodeBinding binding, String checkoutCode
    ) throws IOException {
        byte[] body = request.cacheBody(MAX_BODY_BYTES);
        if (body.length > MAX_BODY_BYTES) {
            throw checkoutError(BAD_REQUEST, "Payment request is too large");
        }

        // Parse the JSON bytes so we can check the order ID and payment method.
        JsonNode payment;
        try {
            // Parse the JSON bytes so we can check the order ID and payment method.
            payment = objectMapper.readTree(body);
        } catch (JacksonException ex) {
            throw checkoutError(BAD_REQUEST, "Expected a JSON payment request");
        }

        // validate order id from checkout code and request
        String orderId = payment.path("orderId").stringValue(null);
        if (orderId == null) {
            throw checkoutError(BAD_REQUEST, "Order ID is required");
        }
        verifyOrder(binding, orderId);

        // varify payment method
        String method = payment.path("method").stringValue("");
        if(!Objects.equals(method, PaymentMethod.UPI.toString()) && !Objects.equals(method, PaymentMethod.NETBANKING.toString())) {
            throw checkoutError(BAD_REQUEST, "Choose UPI or Net Banking");
        }

        String idempotencyKey = request.getHeader(IDEMPOTENCY_KEY);
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 128) {
            throw checkoutError(BAD_REQUEST, "An X-Idempotency-Key is required");
        }

        return Map.of(
                "X-Merchant-Id", binding.merchantId().toString(),
                IDEMPOTENCY_KEY, checkoutPaymentKey(checkoutCode, idempotencyKey)
        );
    }

    private static String checkoutPaymentKey(String checkoutCode, String browserKey) {
        // The same browser key can be used by different checkouts.
        return CHECKOUT_KEY_PREFIX + sha256(checkoutCode + ":" + browserKey);
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public Map<String, String> authenticateOrderRequest(PathContainer path, CheckoutCodeBinding binding) {
        var orderId = ORDER_PATH.matchAndExtract(path).getUriVariables().get("orderId");
        if (orderId == null) {
            throw checkoutError(BAD_REQUEST, "Checkout authentication is not allowed for the endpoint");
        }
        verifyOrder(binding, orderId);

        return Map.of(
                "X-Merchant-Id", binding.merchantId().toString()
        );
    }

    CheckoutCodeBinding findInRedis(String code) {
        try {
            return checkoutCodeStore.find(code).orElseThrow(() -> checkoutError(UNAUTHORIZED, INVALID_CODE_MESSAGE));
        } catch (DataAccessException ex) {
            throw checkoutError(SERVICE_UNAVAILABLE, "Checkout verification is temporarily unavailable");
        }
    }

    void verifyOrder(CheckoutCodeBinding binding, String orderId) {
        boolean orderMatches;
        try {
            orderMatches = binding.orderId().equals(UUID.fromString(orderId));
        } catch (IllegalArgumentException ex) {
            orderMatches = false;
        }
        if (!orderMatches) {
            throw checkoutError(UNAUTHORIZED, INVALID_CODE_MESSAGE);
        }
    }

    private static GatewayAuthenticationException checkoutError(HttpStatus status, String message) {
        String errorCode = switch (status) {
            case BAD_REQUEST -> "INVALID_CHECKOUT_AUTH";
            case SERVICE_UNAVAILABLE -> "CHECKOUT_VERIFICATION_UNAVAILABLE";
            default -> status.name();
        };
        return new GatewayAuthenticationException(status, errorCode, message);
    }
}
