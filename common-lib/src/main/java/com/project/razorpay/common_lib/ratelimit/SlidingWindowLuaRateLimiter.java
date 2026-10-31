package com.project.razorpay.common_lib.ratelimit;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.List;
import java.util.UUID;

@Slf4j
@RequiredArgsConstructor
public class SlidingWindowLuaRateLimiter implements RateLimiter {

    private static final String KEY_PREFIX = "ratelimit:sliding:";
    private static final RedisScript<List> SCRIPT = RedisScript.of(
            new ClassPathResource("redis/sliding-window-rate-limiter.lua"),
            List.class
    );

    private final StringRedisTemplate redis;

    @Override
    public RateLimitResult check(String key, int maxRequestAllowed, long windowSeconds) {
        try {
            long nowMs = System.currentTimeMillis();
            long windowMs = windowSeconds * 1000;
            long floorMs = nowMs - windowMs;

            List result = redis.execute(
                    SCRIPT,
                    List.of(KEY_PREFIX + key),
                    String.valueOf(nowMs),
                    String.valueOf(floorMs),
                    String.valueOf(maxRequestAllowed),
                    String.valueOf(windowSeconds + 1),
                    UUID.randomUUID().toString()
            );

            if (result == null || result.size() < 3) {
                return RateLimitResult.allowed(maxRequestAllowed);
            }

            boolean allowed = ((Number) result.get(0)).longValue() == 1L;
            int remaining = ((Number) result.get(1)).intValue();
            long oldestScoreMs = ((Number) result.get(2)).longValue();

            if (allowed) {
                return RateLimitResult.allowed(remaining);
            }

            int retryAfterSeconds = calculateRetryAfterSeconds(oldestScoreMs, windowMs, nowMs, windowSeconds);
            return RateLimitResult.denied(retryAfterSeconds);
        } catch (DataAccessException e) {
            log.warn("Rate limiter unavailable, failing open for key={}", key, e);
            return RateLimitResult.allowed(maxRequestAllowed);
        }
    }

    private int calculateRetryAfterSeconds(long oldestScoreMs, long windowMs, long nowMs, long windowSeconds) {
        if (oldestScoreMs <= 0) {
            return (int) windowSeconds;
        }

        long retryAfterMs = oldestScoreMs + windowMs - nowMs;
        return Math.max(1, (int) Math.ceil(retryAfterMs / 1000.0));
    }
}
