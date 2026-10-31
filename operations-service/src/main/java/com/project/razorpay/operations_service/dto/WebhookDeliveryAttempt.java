package com.project.razorpay.operations_service.dto;

import java.util.UUID;

public record WebhookDeliveryAttempt(
        UUID eventId,
        String targetUrl,
        String signature,
        String requestBody
) {
}
