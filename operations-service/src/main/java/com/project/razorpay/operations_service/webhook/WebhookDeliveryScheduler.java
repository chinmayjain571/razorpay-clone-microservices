package com.project.razorpay.operations_service.webhook;

import com.project.razorpay.common_lib.enums.WebhookEventStatus;
import com.project.razorpay.operations_service.entity.WebhookEvent;
import com.project.razorpay.operations_service.repository.WebhookEventRepository;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

@Slf4j
@Component
@RequiredArgsConstructor
public class WebhookDeliveryScheduler {

    private final WebhookRetryQueue retryQueue;
    private final WebhookEventRepository webhookEventRepository;
    private final WebhookDeliverExecutor deliverExecutor;

    private ExecutorService virtualThreadExecutor;
    private Semaphore deliveryPermits;

    @Value("${app.webhook.delivery.poll-batch-size:100}")
    private int batchSize;

    @Value("${app.webhook.delivery.max-concurrency:50}")
    private int maxConcurrency;

    @PostConstruct
    void init() {
        if (maxConcurrency <= 0) {
            throw new IllegalArgumentException("Webhook max concurrency must be greater than zero");
        }

        virtualThreadExecutor = Executors.newVirtualThreadPerTaskExecutor();
        deliveryPermits = new Semaphore(maxConcurrency);
    }

    @PreDestroy
    void shutdown() {
        virtualThreadExecutor.shutdown();
    }

    @Scheduled(fixedDelay = 1000)
    @SchedulerLock(name = "operations-service-webhook-delivery-poll-and-deliver", lockAtMostFor = "10s", lockAtLeastFor = "1s")
    public void pollAndDeliver() {
        int availableCapacity = Math.min(batchSize, deliveryPermits.availablePermits());
        if (availableCapacity <= 0) return;

        Set<UUID> due = retryQueue.pollDue(availableCapacity);

        if (due.isEmpty()) return;

        for (UUID webhookEventId: due) {
            submitDelivery(webhookEventId);
        }
    }

    private void submitDelivery(UUID webhookEventId) {
        if (!deliveryPermits.tryAcquire()) {
            retryQueue.enqueue(webhookEventId, LocalDateTime.now());
            return;
        }

        try {
            virtualThreadExecutor.execute(() -> {
                try {
                    deliverExecutor.deliver(webhookEventId);
                } catch (Exception e) {
                    log.error("Unexpected webhook delivery failure eventId={}", webhookEventId, e);
                } finally {
                    deliveryPermits.release();
                }
            });
        } catch (RuntimeException submissionError) {
            deliveryPermits.release();
            retryQueue.enqueue(webhookEventId, LocalDateTime.now());
            log.error("Could not submit webhook delivery eventId={}", webhookEventId, submissionError);
        }
    }

    @Scheduled(fixedDelay = 10000)
    public void reconcileFromDatabase() {
        LocalDateTime now = LocalDateTime.now();
        List<WebhookEvent> due = webhookEventRepository
                .findByStatusAndNextRetryAtBefore(WebhookEventStatus.PENDING, now);

        for (WebhookEvent event: due) {
            retryQueue.enqueueIfAbsent(event.getId(), event.getNextRetryAt());
        }
    }
}
