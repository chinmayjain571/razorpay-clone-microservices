package com.project.razorpay.operations_service.outbox;

import com.project.razorpay.common_lib.enums.OutboxStatus;
import com.project.razorpay.operations_service.entity.OutboxEvent;
import com.project.razorpay.operations_service.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Component
@RequiredArgsConstructor
public class OutboxResultHandler {

    private final OutboxEventRepository outboxEventRepository;
    private static final int MAX_ATTEMPTS = 3;

    @Transactional
    public void handleEventPublished(OutboxEvent event) {
        event.setStatus(OutboxStatus.PUBLISHED);
        event.setPublishedAt(LocalDateTime.now());
        outboxEventRepository.save(event);
    }

    @Transactional
    public void handleEventFailed(OutboxEvent event, String errorMessage) {
        event.setAttempts(event.getAttempts()+1);
        String safeErrorMessage = errorMessage == null ? "Unknown Kafka publishing error" : errorMessage;
        event.setLastError(
                safeErrorMessage.length() < 1000
                        ? safeErrorMessage
                        : safeErrorMessage.substring(0, 1000));
        if (event.getAttempts() >= MAX_ATTEMPTS) {
            event.setStatus(OutboxStatus.FAILED);
        }
        outboxEventRepository.save(event);
    }
}
