package com.project.razorpay.operations_service.settlement;

import com.project.razorpay.common_lib.enums.ChaosMode;
import com.project.razorpay.common_lib.enums.SettlementStatus;
import com.project.razorpay.operations_service.entity.Settlement;
import com.project.razorpay.operations_service.repository.SettlementRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class BankSettlementCallbackSimulator {

    private final SettlementRepository settlementRepository;
    private final SettlementTransactionExecutor settlementTransactionExecutor;
    private final SettlementSimulatorConfig simulatorConfig;

    @Scheduled(fixedDelayString = "${settlement.simulator.poll-interval-ms:5000}")
    @SchedulerLock(name = "operations-service-bank-settlement-simulator", lockAtMostFor = "10s", lockAtLeastFor = "1s")
    public void processCallbacks() {
        List<Settlement> settlements = settlementRepository.findByStatus(SettlementStatus.PENDING);
        log.info("Simulating callbacks for {} settlements", settlements.size());

        if (settlements.isEmpty()) return;

        for (Settlement settlement: settlements) {
            simulateCallback(settlement);
        }
    }

    private void simulateCallback(Settlement settlement) {
        LocalDateTime callbackDueAt = dueAt(settlement);
        if (callbackDueAt == null || LocalDateTime.now().isBefore(callbackDueAt)) {
            return;
        }

        ChaosMode chaosMode = simulatorConfig.getChaosMode();
        switch (chaosMode) {
            case SUCCESS -> resolve(settlement, true);
            case FAILURE -> resolve(settlement, false);
            case TIMEOUT -> log.debug(
                    "Settlement callback timed out for settlementId: {}",
                    settlement.getId()
            );
            case NORMAL, SLOW -> resolve(settlement, shouldSucceed(settlement));
        }
    }

    private LocalDateTime dueAt(Settlement settlement) {
        LocalDateTime transferInitiatedAt = settlement.getTransferInitiatedAt();
        if (transferInitiatedAt == null) {
            transferInitiatedAt = settlement.getUpdatedAt() != null
                    ? settlement.getUpdatedAt()
                    : settlement.getCreatedAt();
        }

        if (transferInitiatedAt == null) {
            log.warn(
                    "Cannot simulate callback because no transfer timestamp exists for settlementId: {}",
                    settlement.getId()
            );
            return null;
        }

        int range = simulatorConfig.getMaxDelaySeconds() - simulatorConfig.getMinDelaySeconds();
        int delaySeconds = simulatorConfig.getMinDelaySeconds()
                + Math.floorMod(settlement.getId().hashCode(), range + 1);

        if (simulatorConfig.getChaosMode() == ChaosMode.SLOW) {
            delaySeconds *= 2;
        }

        return transferInitiatedAt.plusSeconds(delaySeconds);
    }

    private boolean shouldSucceed(Settlement settlement) {
        int bucket = Math.floorMod(settlement.getId().hashCode(), 100);
        return bucket < simulatorConfig.getSuccessRate();
    }

    private void resolve(Settlement settlement, boolean success) {
        log.info(
                "Initiating simulated settlement callback for settlementId: {}, success: {}",
                settlement.getId(),
                success
        );

        if (success) {
            settlementTransactionExecutor.resolveTransfer(settlement.getId(), null, null);
            return;
        }

        settlementTransactionExecutor.resolveTransfer(
                settlement.getId(),
                "SIM_BANK_TRANSFER_FAILED",
                "Simulated settlement bank transfer failure"
        );
    }
}
