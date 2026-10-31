package com.project.razorpay.operations_service.webhook;

import java.time.LocalDateTime;

public record WebhookFailureResult(
        boolean retryRequired,
        LocalDateTime nextRetryAt
) {
    public static WebhookFailureResult retryAt(LocalDateTime nextRetryAt) {
        return new WebhookFailureResult(true, nextRetryAt);
    }

    public static WebhookFailureResult dead() {
        return new WebhookFailureResult(false, null);
    }
}
