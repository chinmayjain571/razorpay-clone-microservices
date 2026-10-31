package com.project.razorpay.merchant_service.dto.request;

import com.project.razorpay.common_lib.enums.Environment;

public record CreateApiKeyRequest(
        Environment environment
) {
}
