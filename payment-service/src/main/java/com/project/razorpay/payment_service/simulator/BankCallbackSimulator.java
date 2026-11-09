package com.project.razorpay.payment_service.simulator;

import com.project.razorpay.common_lib.enums.ChaosMode;
import com.project.razorpay.common_lib.enums.PaymentStatus;
import com.project.razorpay.common_lib.util.RandomizerUtil;
import com.project.razorpay.payment_service.entity.Payment;
import com.project.razorpay.payment_service.repository.PaymentRepository;
import com.project.razorpay.payment_service.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Component
@Slf4j
@RequiredArgsConstructor
public class BankCallbackSimulator {

    private final PaymentRepository paymentRepository;
    private final PaymentService paymentService;
    private final SimulatorConfig simulatorConfig;

    private LocalDateTime lastCreatedAt;
    private UUID lastPaymentId;

    @Scheduled(fixedDelayString = "${payment.simulator.poll-interval-ms:5000}")
    @SchedulerLock(name = "payment-service-bank-callback-simulator", lockAtMostFor = "1m", lockAtLeastFor = "1s")
    public void processCallbacks() {

        LocalDateTime globalWindow = LocalDateTime.now().minusSeconds(1);

        List<Payment> candidates = nextBatch(globalWindow);

        log.info("Simulating payments for {} payments", candidates.size());

        if (candidates.isEmpty())
            return;

        // Advance before callbacks so a failed or not-yet-due payment cannot hold
        // later payments behind the same first page on every poll.
        Payment lastPayment = candidates.getLast();
        lastCreatedAt = lastPayment.getCreatedAt();
        lastPaymentId = lastPayment.getId();

        for (Payment payment: candidates) {
            try {
                simulateCallback(payment);
            } catch (Exception e) {
                log.warn("Bank callback simulation failed, paymentId={}", payment.getId(), e);
            }
        }
    }

    private List<Payment> nextBatch(LocalDateTime globalWindow) {
        PageRequest page = PageRequest.of(0, simulatorConfig.getBatchSize());
        if (lastCreatedAt != null && lastPaymentId != null) {
            List<Payment> continuation = paymentRepository.findReadyForAuthorizationCallbackAfter(
                    PaymentStatus.AUTHORIZING, globalWindow, lastCreatedAt, lastPaymentId, page);
            if (!continuation.isEmpty()) {
                return continuation;
            }
            // Revisit outstanding failures and delayed payments after the scan wraps.
            lastCreatedAt = null;
            lastPaymentId = null;
        }
        return paymentRepository.findReadyForAuthorizationCallback(PaymentStatus.AUTHORIZING, globalWindow, page);
    }

    private void simulateCallback(Payment payment) {
        if (payment.getProcessorReference() == null || payment.getProcessorReference().isBlank()) {
            // Authorization is recorded before the bank call. Wait until its
            // registration result has been persisted before simulating a callback.
            return;
        }
        SimulatorConfig.MethodSimulatorConfig methodConfig = simulatorConfig.configFor(payment.getMethod());

        LocalDateTime dueAt = dueAt(payment, methodConfig);

        if(LocalDateTime.now().isBefore(dueAt)) {
            return;
        }

        ChaosMode chaosMode = simulatorConfig.getChaosMode();

        switch (chaosMode) {
            case SUCCESS -> resolve(payment, true);
            case FAILURE -> resolve(payment, false);
            case TIMEOUT -> {
                log.debug("BankCallback simulator: Payment Timed out");
            }
            case NORMAL, SLOW -> resolve(payment, shouldApprove(payment, methodConfig));
        }
    }

    private LocalDateTime dueAt(Payment payment, SimulatorConfig.MethodSimulatorConfig methodConfig) {

        int range = methodConfig.getMaxDelaySeconds() - methodConfig.getMinDelaySeconds();
        int delaySeconds = methodConfig.getMinDelaySeconds() + Math.floorMod(payment.getId().hashCode(), range+1);

        if (simulatorConfig.getChaosMode() == ChaosMode.SLOW) {
            delaySeconds *= 2;
        }

        return payment.getCreatedAt().plusSeconds(delaySeconds);
    }

    private void resolve(Payment payment, boolean approve) {
        if (approve) {
            String bankRef = payment.getBankReference();
            if (bankRef == null || bankRef.isBlank()) {
                bankRef = "SIM_BANK_REF" + RandomizerUtil.randomBase64(8);
            }
            paymentService.resolveAuthorization(payment.getId(), true, bankRef, null, null);
        } else {
            paymentService.resolveAuthorization(payment.getId(), false, null, "SIM_BANK_ERROR_CODE", "Simulated Bank Decline");
        }
    }

    private boolean shouldApprove(Payment payment, SimulatorConfig.MethodSimulatorConfig methodConfig) {
        int bucket = Math.floorMod(payment.getId().hashCode(), 100);
        return bucket < methodConfig.getSuccessRate();
    }
}
