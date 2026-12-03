package com.project.razorpay.operations_service.settlement;

import com.project.razorpay.common_lib.enums.SettlementStatus;
import com.project.razorpay.operations_service.repository.SettlementRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Component
@RequiredArgsConstructor
@Slf4j
public class SettlementInitiationRetryJob {

    private static final PageRequest BATCH = PageRequest.of(0, 25);

    private final SettlementRepository settlementRepository;
    private final SettlementTransferService transferService;

    @Scheduled(fixedDelayString = "${settlement.retry.poll-interval-ms:5000}")
    @SchedulerLock(name = "operations-service-settlement-initiation-retry", lockAtMostFor = "5m")
    public void retryUnconfirmedTransfers() {
        var dueIds = settlementRepository.findTransferRetryIds(SettlementStatus.INITIATED,
                LocalDateTime.now(ZoneOffset.UTC), BATCH);
        for (var settlementId : dueIds) {
            try {
                transferService.retryTransfer(settlementId);
            } catch (RuntimeException ex) {
                log.warn("Settlement initiation retry failed for settlementId={} ({})",
                        settlementId, ex.getClass().getSimpleName());
            }
        }
    }
}
