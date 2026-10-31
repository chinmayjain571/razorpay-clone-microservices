package com.project.razorpay.common_lib.ratelimit;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;

@Slf4j
@RequiredArgsConstructor
public class  TokenBucketRateLimiter implements RateLimiter {

    private static final String KEY_PREFIX = "ratelimit:bucket:";
    private static final RedisScript<List> SCRIPT = RedisScript.of(
            new ClassPathResource("redis/token-bucket-rate-limiter.lua"),
            List.class
    );

    private final StringRedisTemplate redis;

    @Override
    public RateLimitResult check(String key, int maxRequestAllowed, long windowSeconds) {
        try {
            String redisKey = KEY_PREFIX + key;
            double refillPerSecond = (double) maxRequestAllowed / windowSeconds; // 1
            long ttlSeconds = windowSeconds * 2;

            List result = redis.execute(
                    SCRIPT,
                    List.of(redisKey),
                    String.valueOf(maxRequestAllowed),
                    String.valueOf(refillPerSecond),
                    String.valueOf(System.currentTimeMillis()),
                    String.valueOf(ttlSeconds)
            );

            if (result == null || result.size() < 3) {
                return RateLimitResult.allowed(maxRequestAllowed);
            }

            boolean allowed = ((Number) result.get(0)).longValue() == 1L;
            int remaining = ((Number) result.get(1)).intValue();
            int retryAfterSeconds = ((Number) result.get(2)).intValue();

            if (allowed) {
                return RateLimitResult.allowed(remaining);
            }

            return RateLimitResult.denied(Math.max(1, retryAfterSeconds));
        } catch (DataAccessException e) {
            log.warn("Rate limiter unavailable, failing open for key={}", key, e);
            return RateLimitResult.allowed(maxRequestAllowed);
        }
    }
}
