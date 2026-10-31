package com.project.razorpay.operations_service.webhook;

import com.project.razorpay.common_lib.enums.WebhookEventStatus;
import com.project.razorpay.operations_service.dto.WebhookDeliveryAttempt;
import com.project.razorpay.operations_service.entity.WebhookEvent;
import com.project.razorpay.operations_service.repository.WebhookEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WebhookDeliveryStateService {

    private static final List<Duration> BACKOFF = List.of(
            Duration.ofMinutes(1),
            Duration.ofMinutes(5),
            Duration.ofMinutes(30),
            Duration.ofHours(2),
            Duration.ofHours(8),
            Duration.ofHours(24)
    );

    private static final int MAX_ATTEMPTS = 7;

    private final WebhookEventRepository webhookEventRepository;
    private final WebhookDlqRecorder webhookDlqRecorder;

    @Transactional
    public Optional<WebhookDeliveryAttempt> startAttempt(UUID webhookEventId) {
        Optional<WebhookEvent> optionalEvent = webhookEventRepository.findById(webhookEventId);

        if (optionalEvent.isEmpty()) {
            return Optional.empty();
        }

        WebhookEvent event = optionalEvent.get();
        if (event.getStatus() == WebhookEventStatus.DELIVERED
                || event.getStatus() == WebhookEventStatus.DEAD) {
            return Optional.empty();
        }

        event.setAttempts(event.getAttempts() + 1);
        event.setLastAttemptAt(LocalDateTime.now());

        return Optional.of(new WebhookDeliveryAttempt(
                event.getId(),
                event.getTargetUrl(),
                event.getSignature(),
                event.getRequestBody()
        ));
    }

    @Transactional
    public void markDelivered(UUID webhookEventId, int responseCode) {
        WebhookEvent event = requireEvent(webhookEventId);
        event.setStatus(WebhookEventStatus.DELIVERED);
        event.setLastResponseCode(responseCode);
        event.setLastResponseBody(null);
        event.setNextRetryAt(null);
        event.setDeliveredAt(LocalDateTime.now());
    }

    @Transactional
    public WebhookFailureResult markFailed(UUID webhookEventId, String error) {
        WebhookEvent event = requireEvent(webhookEventId);
        String safeError = sanitizeError(error);
        event.setLastResponseBody(safeError);

        if (event.getAttempts() >= MAX_ATTEMPTS) {
            webhookDlqRecorder.recordAfterAttemptsExhausted(webhookEventId, safeError);
            return WebhookFailureResult.dead();
        }

        Duration backoff = BACKOFF.get(event.getAttempts() - 1);
        LocalDateTime nextRetryAt = LocalDateTime.now().plus(backoff);
        event.setStatus(WebhookEventStatus.FAILED);
        event.setNextRetryAt(nextRetryAt);

        return WebhookFailureResult.retryAt(nextRetryAt);
    }

    private WebhookEvent requireEvent(UUID webhookEventId) {
        return webhookEventRepository.findById(webhookEventId)
                .orElseThrow(() -> new IllegalStateException(
                        "Webhook event not found while updating delivery state: " + webhookEventId
                ));
    }

    private String sanitizeError(String error) {
        if (error == null || error.isBlank()) {
            return "Unknown webhook delivery error";
        }

        return error.length() <= 1000
                ? error
                : error.substring(0, 1000);
    }
}
