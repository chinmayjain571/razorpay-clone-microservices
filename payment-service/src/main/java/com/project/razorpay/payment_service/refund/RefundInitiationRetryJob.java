package com.project.razorpay.payment_service.refund;

import com.project.razorpay.common_lib.enums.RefundStatus;
import com.project.razorpay.payment_service.repository.RefundRepository;
import com.project.razorpay.payment_service.service.RefundService;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnExpression("${refund.retry.enabled:${refund.simulator.enabled:true}}")
@Slf4j
public class RefundInitiationRetryJob {

    private final RefundRepository refundRepository;
    private final RefundService refundService;
    private final PageRequest batch;

    public RefundInitiationRetryJob(RefundRepository refundRepository, RefundService refundService,
                                    @Value("${refund.retry.batch-size:${refund.simulator.batch-size:100}}") int batchSize) {
        this.refundRepository = refundRepository;
        this.refundService = refundService;
        this.batch = PageRequest.of(0, batchSize);
    }

    // Keep legacy settings and the existing lock during the config rollout.
    @Scheduled(fixedDelayString = "${refund.retry.poll-interval-ms:${refund.simulator.poll-interval-ms:5000}}")
    @SchedulerLock(name = "payment-service-refund-callback-simulator", lockAtMostFor = "1m", lockAtLeastFor = "1s")
    public void retryPendingRefunds() {
        for (var refund : refundRepository.findByStatusOrderByCreatedAtAsc(RefundStatus.PENDING, batch)) {
            try {
                refundService.retryInitiation(refund.getId());
            } catch (Exception ex) {
                log.warn("Refund initiation recovery failed, refundId={}", refund.getId(), ex);
            }
        }
    }
}
