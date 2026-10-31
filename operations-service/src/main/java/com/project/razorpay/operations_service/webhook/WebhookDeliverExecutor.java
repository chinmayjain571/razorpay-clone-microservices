package com.project.razorpay.operations_service.webhook;

import com.project.razorpay.operations_service.dto.WebhookDeliveryAttempt;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Optional;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class WebhookDeliverExecutor {

    private final WebhookDeliveryStateService deliveryStateService;
    private final WebhookRetryQueue webhookRetryQueue;
    private final RestClient restClient;

    @Value("${webhook.delivery.signature-header:X-Razorpay-Signature}")
    private String signatureHeader;

    public void deliver(UUID webhookEventId) {
        Optional<WebhookDeliveryAttempt> optionalAttempt =
                deliveryStateService.startAttempt(webhookEventId);

        if (optionalAttempt.isEmpty()) {
            log.warn("Webhook event {} was not found or is no longer deliverable", webhookEventId);
            return;
        }

        WebhookDeliveryAttempt attempt = optionalAttempt.get();

        try {
            var response = restClient.post()
                    .uri(attempt.targetUrl())
                    .header(signatureHeader, attempt.signature())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(attempt.requestBody())
                    .retrieve()
                    .toBodilessEntity();

            int statusCode = response.getStatusCode().value();

            if (response.getStatusCode().is2xxSuccessful()) {
                deliveryStateService.markDelivered(webhookEventId, statusCode);
                log.info("Successfully called the merchant for webhook event: {}", webhookEventId);
                return;
            }

            handleAttemptFailed(webhookEventId, "HTTP " + statusCode);

        } catch (RestClientException e) {
            handleAttemptFailed(webhookEventId, e.getMessage());
            log.error("Got RestClientException", e);
        }
    }

    private void handleAttemptFailed(UUID webhookEventId, String error) {
        WebhookFailureResult result = deliveryStateService.markFailed(webhookEventId, error);

        if (!result.retryRequired()) {
            log.error("Webhook event {} exhausted all delivery attempts and was moved to DLQ",
                    webhookEventId);
            return;
        }

        webhookRetryQueue.enqueue(webhookEventId, result.nextRetryAt());
        log.error("Webhook event {} failed; next retry at {}",
                webhookEventId, result.nextRetryAt());
    }
}
