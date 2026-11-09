package com.project.razorpay.payment_service.simulator;

import com.project.razorpay.common_lib.enums.ChaosMode;
import com.project.razorpay.common_lib.enums.RefundStatus;
import com.project.razorpay.payment_service.entity.Refund;
import com.project.razorpay.payment_service.repository.RefundRepository;
import com.project.razorpay.payment_service.service.RefundService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
@ConditionalOnProperty(prefix = "refund.simulator", name = "enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class RefundCallbackSimulator {

    private final RefundRepository refundRepository;
    private final RefundService refundService;
    private final RefundSimulatorConfig simulatorConfig;

    @Scheduled(fixedDelayString = "${refund.simulator.poll-interval-ms:5000}")
    @SchedulerLock(name = "payment-service-refund-callback-simulator", lockAtMostFor = "1m", lockAtLeastFor = "1s")
    public void processCallbacks() {
        if (!simulatorConfig.isEnabled()) {
            return;
        }

        PageRequest page = PageRequest.of(0, simulatorConfig.getBatchSize());

        // A restart between committing the request and contacting the bank leaves
        // PENDING records behind. Reuse the same refundId for safe recovery.
        for (Refund refund : refundRepository.findByStatusOrderByCreatedAtAsc(RefundStatus.PENDING, page)) {
            try {
                refundService.retryInitiation(refund.getId());
            } catch (Exception e) {
                log.warn("Refund initiation recovery failed, refundId={}", refund.getId(), e);
            }
        }

        for (Refund refund : refundRepository.findByStatusOrderByCreatedAtAsc(RefundStatus.PROCESSING, page)) {
            try {
                simulateCallback(refund);
            } catch (Exception e) {
                log.warn("Refund callback simulation failed, refundId={}", refund.getId(), e);
            }
        }
    }

    private void simulateCallback(Refund refund) {
        if (refund.getProcessingAt() == null) {
            log.warn("Refund has no processing timestamp, refundId={}", refund.getId());
            return;
        }

        int range = simulatorConfig.getMaxDelaySeconds() - simulatorConfig.getMinDelaySeconds() + 1;
        long delay = simulatorConfig.getMinDelaySeconds() + Math.floorMod(refund.getId().hashCode(), range);
        if (simulatorConfig.getChaosMode() == ChaosMode.SLOW) {
            delay *= 2;
        }

        if (LocalDateTime.now().isBefore(refund.getProcessingAt().plusSeconds(delay))) {
            return;
        }

        switch (simulatorConfig.getChaosMode()) {
            case TIMEOUT -> log.debug("Refund callback not received, refundId={}", refund.getId());
            case SUCCESS -> resolve(refund, true);
            case FAILURE -> resolve(refund, false);
            case NORMAL, SLOW -> resolve(refund,
                    Math.floorMod(refund.getId().hashCode(), 100) < simulatorConfig.getSuccessRate());
        }
    }

    private void resolve(Refund refund, boolean success) {
        if (success) {
            refundService.resolveRefund(refund.getId(), true,
                    "SIM_REFUND_BANK_REF_" + refund.getId(), null, null);
        } else {
            refundService.resolveRefund(refund.getId(), false, null,
                    "SIM_BANK_REFUND_FAILED", "Simulated bank refund rejection");
        }
    }
}
