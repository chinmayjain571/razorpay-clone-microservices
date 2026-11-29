package com.project.razorpay.api_gateway_service.auth_handler;

import com.project.razorpay.api_gateway_service.exception.GatewayAuthenticationException;
import com.project.razorpay.api_gateway_service.security.HeaderAugmentingRequestWrapper;
import com.project.razorpay.common_lib.checkout.CheckoutCodeStore;
import com.project.razorpay.common_lib.dto.CheckoutCodeBinding;
import com.project.razorpay.common_lib.enums.PaymentMethod;
import com.project.razorpay.common_lib.exception.RateLimitException;
import com.project.razorpay.common_lib.ratelimit.RateLimitResult;
import com.project.razorpay.common_lib.ratelimit.RateLimiter;
import com.project.razorpay.common_lib.web.MerchantContextFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.util.ContentCachingResponseWrapper;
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
import java.util.UUID;

import static org.springframework.http.HttpStatus.BAD_GATEWAY;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;

@Component
@RequiredArgsConstructor
public class CheckoutCodeAuthHandler {

    private static final String CHECKOUT_PREFIX = "Checkout ";
    private static final String IDEMPOTENCY_KEY = "X-Idempotency-Key";
    private static final String CHECKOUT_KEY_PREFIX = "checkout:";
    private static final String TOKENIZATION_KEY_PREFIX = "checkout-tokenize:";
    private static final String TOKENIZATION_BINDING = CheckoutCodeAuthHandler.class.getName() + ".tokenizationBinding";
    private static final String CARD_TOKEN_KEY_PREFIX = "checkout:card-token:";
    private static final PathPattern ORDER_PATH = PathPatternParser.defaultInstance.parse("/v1/orders/{orderId}");
    private static final PathPattern PAYMENT_INIT_PATH = PathPatternParser.defaultInstance.parse("/v1/payments");
    private static final PathPattern PAYMENT_STATUS_PATH = PathPatternParser.defaultInstance.parse("/v1/payments/{paymentId}/status");
    private static final PathPattern CHECKOUT_RETURN_URL_PATH =
            PathPatternParser.defaultInstance.parse("/v1/merchants/webhooks/checkout-return-url");
    private static final PathPattern TOKENIZATION_PATH = PathPatternParser.defaultInstance.parse("/v1/vault/tokenize");
    private static final int MAX_BODY_BYTES = 16 * 1024;
    private static final String INVALID_CODE_MESSAGE = "Invalid or expired checkout code";
    private final ObjectMapper objectMapper;
    private final CheckoutCodeStore checkoutCodeStore;
    private final RateLimiter rateLimiter;
    private final StringRedisTemplate redis;

    @Value("${app.rate-limit.use-case.checkout-code.requests-per-minute:60}")
    private int requestsPerMinute;

    public Map<String, String> authenticate(
            HeaderAugmentingRequestWrapper request, HttpServletResponse response, PathContainer path, String authHeader
    ) throws IOException {

        response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());

        String checkoutCode = authHeader.substring(CHECKOUT_PREFIX.length());
        // Get order id and merchant id from binding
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
            return authorizePaymentRequest(request, binding, checkoutCode);
        }

        var orderPath = ORDER_PATH.matchAndExtract(path);
        if (orderPath != null) {
            return authorizeOrderRead(binding, orderPath.getUriVariables().get("orderId"));
        }

        if (PAYMENT_STATUS_PATH.matches(path)) {
            // Compare the same order ID that Payment Service will use for the lookup.
            String[] orderIds = request.getParameterValues("orderId");
            if (orderIds == null || orderIds.length != 1 || orderIds[0].isBlank()) {
                throw checkoutError(BAD_REQUEST, "A single orderId is required");
            }
            return authorizeOrderRead(binding, orderIds[0]);
        }

        if (TOKENIZATION_PATH.matches(path)) {
            request.setAttribute(TOKENIZATION_BINDING, binding);
            return buildCheckoutPostHeaders(request, binding, checkoutCode, TOKENIZATION_KEY_PREFIX);
        }

        if (CHECKOUT_RETURN_URL_PATH.matches(path)) {
            // The return URL belongs to the merchant verified by the checkout code.
            return Map.of(MerchantContextFilter.MERCHANT_ID_HEADER, binding.merchantId().toString());
        }

        throw checkoutError(FORBIDDEN, "Checkout authentication is not allowed for this endpoint");
    }

    public Map<String, String> authorizePaymentRequest(
            HeaderAugmentingRequestWrapper request, CheckoutCodeBinding binding, String checkoutCode
    ) throws IOException {
        byte[] body = request.cacheBody(MAX_BODY_BYTES);
        if (body.length > MAX_BODY_BYTES) {
            throw checkoutError(BAD_REQUEST, "Payment request is too large");
        }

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

        String method = payment.path("method").stringValue("");
        if (PaymentMethod.CARD.name().equals(method)) {
            verifyCardTokenBindingInRedis(payment.path("methodDetails"), binding);
        } else if (!PaymentMethod.UPI.name().equals(method) && !PaymentMethod.NETBANKING.name().equals(method)) {
            throw checkoutError(BAD_REQUEST, "Choose Card, UPI or Net Banking");
        }

        return buildCheckoutPostHeaders(request, binding, checkoutCode, CHECKOUT_KEY_PREFIX);
    }

    private static Map<String, String> buildCheckoutPostHeaders(
            HttpServletRequest request, CheckoutCodeBinding binding, String checkoutCode, String keyPrefix
    ) {
        String idempotencyKey = request.getHeader(IDEMPOTENCY_KEY);
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 128) {
            throw checkoutError(BAD_REQUEST, "An X-Idempotency-Key is required");
        }

        return Map.of(
                MerchantContextFilter.MERCHANT_ID_HEADER, binding.merchantId().toString(),
                IDEMPOTENCY_KEY, keyPrefix + sha256(checkoutCode + ":" + idempotencyKey)
        );
    }

    public void forwardCheckoutRequest(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain, String authHeader
    ) throws ServletException, IOException {
        var binding = (CheckoutCodeBinding) request.getAttribute(TOKENIZATION_BINDING);
        if (binding == null) {
            chain.doFilter(request, response);
            return;
        }

        // Bind the token before returning a successful Vault response to Checkout.
        var vaultResponse = new ContentCachingResponseWrapper(response);
        chain.doFilter(request, vaultResponse);
        int status = vaultResponse.getStatus();
        if (status >= 200 && status < 300) {
            try {
                saveCardTokenBindingInRedis(vaultResponse.getContentAsByteArray(), binding, authHeader);
            } catch (GatewayAuthenticationException e) {
                vaultResponse.reset();
                response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
                throw e;
            }
        }
        vaultResponse.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
        vaultResponse.copyBodyToResponse();
    }

    // Stores the hashed card token in redis as key with value merchant id and order id
    private void saveCardTokenBindingInRedis(byte[] vaultResponse, CheckoutCodeBinding binding, String authHeader) {
        String token;
        try {
            JsonNode result = objectMapper.readTree(vaultResponse);
            token = result == null ? "" : result.path("token").stringValue("");
        } catch (JacksonException ex) {
            throw checkoutError(BAD_GATEWAY, "Vault returned an invalid card token response");
        }
        if (token.isBlank()) {
            throw checkoutError(BAD_GATEWAY, "Vault returned an invalid card token response");
        }

        try {
            // The token is usable for this checkout only while its checkout code is valid.
            var ttl = checkoutCodeStore.remainingTtl(authHeader.substring(CHECKOUT_PREFIX.length()))
                    .orElseThrow(() -> checkoutError(UNAUTHORIZED, INVALID_CODE_MESSAGE));
            String key = CARD_TOKEN_KEY_PREFIX + sha256(token);
            String owner = cardTokenOwner(binding);
            var values = redis.opsForValue();
            if (!Boolean.TRUE.equals(values.setIfAbsent(key, owner, ttl)) && !owner.equals(values.get(key))) {
                throw checkoutError(BAD_GATEWAY, "Vault returned a card token for another checkout");
            }
        } catch (DataAccessException ex) {
            throw checkoutError(SERVICE_UNAVAILABLE, "Card token verification is temporarily unavailable");
        }
    }

    private void verifyCardTokenBindingInRedis(JsonNode details, CheckoutCodeBinding binding) {
        String token = details.path("token").stringValue("");
        if (!details.isObject() || details.size() != 1 || token.isBlank()) {
            throw checkoutError(BAD_REQUEST, "A Vault card token is required");
        }

        try {
            String owner = redis.opsForValue().get(CARD_TOKEN_KEY_PREFIX + sha256(token));
            if (!cardTokenOwner(binding).equals(owner)) {
                throw checkoutError(BAD_REQUEST, "The card token is invalid or expired for this checkout");
            }
        } catch (DataAccessException ex) {
            throw checkoutError(SERVICE_UNAVAILABLE, "Card token verification is temporarily unavailable");
        }
    }

    private static String cardTokenOwner(CheckoutCodeBinding binding) {
        return binding.merchantId() + ":" + binding.orderId();
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private Map<String, String> authorizeOrderRead(CheckoutCodeBinding binding, String orderId) {
        verifyOrder(binding, orderId);

        return Map.of(
                MerchantContextFilter.MERCHANT_ID_HEADER, binding.merchantId().toString()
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
            case FORBIDDEN -> "AUTH_SCHEME_NOT_ALLOWED";
            case SERVICE_UNAVAILABLE -> "CHECKOUT_VERIFICATION_UNAVAILABLE";
            default -> status.name();
        };
        return new GatewayAuthenticationException(status, errorCode, message);
    }
}
