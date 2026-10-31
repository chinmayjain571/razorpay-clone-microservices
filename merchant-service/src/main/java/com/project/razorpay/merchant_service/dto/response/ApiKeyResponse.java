package com.project.razorpay.merchant_service.dto.response;

import com.project.razorpay.common_lib.enums.Environment;

import java.time.LocalDateTime;
import java.util.UUID;

public record ApiKeyResponse(
    UUID id,
    String keyId,
    Environment environment,
    boolean enabled,
    LocalDateTime lastUsedAt,
    LocalDateTime createdAt
) {
}
