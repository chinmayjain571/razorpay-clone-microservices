package com.project.razorpay.merchant_service.cache;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.Optional;

@Component
@Slf4j
@RequiredArgsConstructor
public class RedisApiKeyCache implements ApiKeyCache {

    private static final String PREFIX = "apikey:";
    private static final Duration TTL = Duration.ofMinutes(5);

    private final StringRedisTemplate stringRedisTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public Optional<ApiKeyCacheEntry> get(String keyId) {
        try {
            String json = stringRedisTemplate.opsForValue().get(PREFIX+keyId);
            if (json == null) {
                log.debug("ApiKey cache miss, keyIdPrefix: {}", keyIdPrefix(keyId));
                return Optional.empty();
            }
            log.debug("ApiKey cache hit, keyIdPrefix: {}", keyIdPrefix(keyId));
            return Optional.of(objectMapper.readValue(json, ApiKeyCacheEntry.class));
        } catch (Exception e) {
            log.warn("ApiKey cache read failed, keyId: {}", keyId, e);
            return Optional.empty();
        }
    }

    @Override
    public void put(String keyId, ApiKeyCacheEntry entry) {
        try {
            stringRedisTemplate.opsForValue().set(PREFIX+keyId,
                    objectMapper.writeValueAsString(entry),
                    TTL);
            log.debug("ApiKey cache put success, keyIdPrefix: {}", keyIdPrefix(keyId));
        } catch (Exception e) {
            log.warn("ApiKey cache put failed, keyId: {}", keyId, e);
        }
    }

    @Override
    public void evict(String keyId) {
        stringRedisTemplate.delete(PREFIX+keyId);
        log.debug("ApiKey cache evicted, keyIdPrefix: {}", keyIdPrefix(keyId));
    }

    private String keyIdPrefix(String keyId) {
        if (keyId == null || keyId.isBlank()) {
            return "unknown";
        }
        return keyId.substring(0, Math.min(12, keyId.length()));
    }
}
