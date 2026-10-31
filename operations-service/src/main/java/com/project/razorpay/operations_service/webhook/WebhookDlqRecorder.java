package com.project.razorpay.operations_service.webhook;

import com.project.razorpay.common_lib.enums.WebhookEventStatus;
import com.project.razorpay.operations_service.entity.DlqEvent;
import com.project.razorpay.operations_service.entity.WebhookEvent;
import com.project.razorpay.operations_service.repository.DlqEventRepository;
import com.project.razorpay.operations_service.repository.WebhookEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class WebhookDlqRecorder {

    private final WebhookEventRepository webhookEventRepository;
    private final DlqEventRepository dlqEventRepository;

    @Transactional
    public void recordAfterAttemptsExhausted(UUID webhookEventId, String finalError) {
        WebhookEvent webhookEvent = webhookEventRepository
                .findById(webhookEventId)
                .orElseThrow(() -> new IllegalStateException(
                        "Webhook event not found while moving to DLQ: "
                                + webhookEventId
                ));

        log.debug(
                "Recording DLQ event for webhookEventId={}",
                webhookEventId
        );

        webhookEvent.setStatus(WebhookEventStatus.DEAD);
        webhookEvent.setNextRetryAt(null);
        webhookEvent.setLastResponseBody(truncateError(finalError));

        DlqEvent dlqEvent = DlqEvent.builder()
                .webhookEvent(webhookEvent)
                .merchantId(webhookEvent.getMerchantId())
                .finalError(truncateError(finalError))
                .payload(webhookEvent.getPayload())
                .movedAt(LocalDateTime.now())
                .build();

        dlqEventRepository.save(dlqEvent);
    }

    public void recordConsumerFailed(ConsumerRecord<String, Map<String, Object>> record, String error) {

        Map<String, Object> envelope = record.value();

        UUID merchantId = null;

        try {
            Map<String, Object> data = (Map<String, Object>) envelope.get("data");
            Object merchantIdRaw = data != null ? data.get("merchantId") : null;
            if (merchantIdRaw != null) {
                merchantId = UUID.fromString(merchantIdRaw.toString());
            }
        } catch (Exception ignored) {

        }
        log.debug("Recording the dlq because consumer failed event with merchantId: {}", merchantId);
        DlqEvent dlqEvent = DlqEvent.builder()
                .webhookEvent(null)
                .merchantId(merchantId)
                .finalError(error)
                .payload(envelope != null ? envelope: Map.of())
                .build();
        dlqEventRepository.save(dlqEvent);
    }

    private String truncateError(String error) {
        if (error == null || error.isBlank()) {
            return "Unknown webhook delivery error";
        }

        return error.length() <= 1000
                ? error
                : error.substring(0, 1000);
    }
}
