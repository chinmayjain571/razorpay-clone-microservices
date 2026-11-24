package com.project.razorpay.common_lib.checkout;

import com.project.razorpay.common_lib.dto.CheckoutCodeBinding;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

@RequiredArgsConstructor
public class CheckoutCodeStore {

    private static final String KEY_PREFIX = "checkout:code:";
    private static final Pattern CODE_FORMAT = Pattern.compile("[A-Za-z0-9_-]{43}");

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    public boolean saveIfAbsent(String code, CheckoutCodeBinding binding, Duration ttl) {
        if (!isValidCode(code)) {
            throw new IllegalArgumentException("Invalid checkout code format");
        }
        String value = objectMapper.writeValueAsString(Objects.requireNonNull(binding));
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(redisKey(code), value, ttl));
    }

    public Optional<CheckoutCodeBinding> find(String code) {
        if (!isValidCode(code)) {
            return Optional.empty();
        }

        // Redis enforces the original expiry and a lookup leaves the binding available.
        String value = redis.opsForValue().get(redisKey(code));
        if (value == null) {
            return Optional.empty();
        }

        CheckoutCodeBinding binding;
        try {
            // transform redis json data into java object
            binding = objectMapper.readValue(value, CheckoutCodeBinding.class);
        } catch (JacksonException e) {
            throw new DataRetrievalFailureException("Invalid checkout code binding in Redis");
        }
        if (binding == null || binding.orderId() == null || binding.merchantId() == null) {
            throw new DataRetrievalFailureException("Invalid checkout code binding in Redis");
        }
        return Optional.of(binding);
    }

    public Optional<Duration> remainingTtl(String code) {
        if (!isValidCode(code)) {
            return Optional.empty();
        }
        Long millis = redis.getExpire(redisKey(code), TimeUnit.MILLISECONDS);
        return millis != null && millis > 0 ? Optional.of(Duration.ofMillis(millis)) : Optional.empty();
    }

    private static boolean isValidCode(String code) {
        return code != null && CODE_FORMAT.matcher(code).matches();
    }

    // Use a SHA-256 hash in the Redis key to keep the raw checkout code out of Redis.
    private String redisKey(String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8));
            return KEY_PREFIX + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
