package com.project.razorpay.operations_service.outbox;

import com.project.razorpay.common_lib.config.KafkaProperties;
import com.project.razorpay.common_lib.enums.OutboxStatus;
import com.project.razorpay.operations_service.entity.OutboxEvent;
import com.project.razorpay.operations_service.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

@Component
@RequiredArgsConstructor
@Slf4j
public class OutboxPoller {

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final KafkaProperties kafkaProperties;
    private final OutboxResultHandler outboxResultHandler;
    private final Set<UUID> inFlightEvents = ConcurrentHashMap.newKeySet();

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:5000}")
    @SchedulerLock(name = "operations-service-outbox-poller", lockAtMostFor = "1m", lockAtLeastFor = "1s")
    public void poll() {

        List<OutboxEvent> pendingEvents = outboxEventRepository
                .findByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING);

        for (OutboxEvent event : pendingEvents) {
            if (!inFlightEvents.add(event.getId())) {
                continue;
            }

            try {
                String topic = kafkaProperties.topicFor(event.getAggregateType());
                String key = extractMerchantId(event.getPayload());

                Map<String, Object> envelope = Map.of(
                        "eventType", event.getEventType(),
                        "aggregateType", event.getAggregateType().name(),
                        "aggregateId", event.getAggregateId().toString(),
                        "data", event.getPayload()
                );

                CompletableFuture<SendResult<String, Object>> sendFuture =
                        kafkaTemplate.send(topic, key, envelope);

                sendFuture.whenComplete((result, throwable) -> {
                    try {
                        if (throwable == null) {
                            log.info(
                                    "Outbox event published, eventId: {}, topic: {}, partition: {}, offset: {}",
                                    event.getId(),
                                    topic,
                                    result.getRecordMetadata().partition(),
                                    result.getRecordMetadata().offset()
                            );
                            outboxResultHandler.handleEventPublished(event);
                        } else {
                            log.error(
                                    "Outbox event failed, eventId: {}, attempts: {}",
                                    event.getId(),
                                    event.getAttempts(),
                                    throwable
                            );
                            outboxResultHandler.handleEventFailed(event, errorMessage(throwable));
                        }
                    } finally {
                        inFlightEvents.remove(event.getId());
                    }
                });
            } catch (Exception e) {
                inFlightEvents.remove(event.getId());
                log.error(
                        "Outbox event could not be sent, eventId: {}, attempts: {}",
                        event.getId(),
                        event.getAttempts(),
                        e
                );
                outboxResultHandler.handleEventFailed(event, errorMessage(e));
            }
        }
    }

    private String errorMessage(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }

        String message = cause.getMessage();
        return message == null || message.isBlank()
                ? cause.getClass().getSimpleName()
                : message;
    }

    private String extractMerchantId(Map<String, Object> payload) {
        Object value = payload.get("merchantId");
        return value != null ? value.toString() : "unknown";
    }
}
