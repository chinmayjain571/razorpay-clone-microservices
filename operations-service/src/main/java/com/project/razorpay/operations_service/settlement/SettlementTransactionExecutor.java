package com.project.razorpay.operations_service.settlement;

import com.project.razorpay.common_lib.dto.PaymentSettlementView;
import com.project.razorpay.common_lib.dto.SettlementBankDetails;
import com.project.razorpay.common_lib.entity.Money;
import com.project.razorpay.common_lib.enums.EventAggregateType;
import com.project.razorpay.common_lib.enums.SettlementActor;
import com.project.razorpay.common_lib.enums.SettlementEvent;
import com.project.razorpay.common_lib.enums.SettlementStatus;
import com.project.razorpay.common_lib.exception.ResourceNotFoundException;
import com.project.razorpay.operations_service.dto.BankSettlementResultRequest;
import com.project.razorpay.operations_service.dto.BankTransferRequest;
import com.project.razorpay.operations_service.entity.Settlement;
import com.project.razorpay.operations_service.entity.SettlementPayment;
import com.project.razorpay.operations_service.entity.SettlementPaymentId;
import com.project.razorpay.operations_service.outbox.OutboxEventPublisher;
import com.project.razorpay.operations_service.repository.SettlementPaymentRepository;
import com.project.razorpay.operations_service.repository.SettlementRepository;
import com.project.razorpay.operations_service.settlement.refund.RefundSettlementAdjustmentService;
import com.project.razorpay.operations_service.settlement.state.SettlementTransitionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Slf4j
@Component
@RequiredArgsConstructor
public class SettlementTransactionExecutor {

    private static final double FEE_RATE = 0.02;
    private static final double GST_RATE = 0.18;
    private static final long TRANSFER_RETRY_DELAY_SECONDS = 30;

    private final SettlementRepository settlementRepository;
    private final SettlementPaymentRepository settlementPaymentRepository;
    private final SettlementTransitionService settlementTransitionService;
    private final OutboxEventPublisher outboxEventPublisher;
    private final SettlementIntegrationGateway settlementIntegrationGateway;
    private final RefundSettlementAdjustmentService refundSettlementAdjustmentService;
    private final SettlementDestinationFingerprint destinationFingerprint;

    @Transactional
    public Optional<BankTransferRequest> prepareTransfer(UUID merchantId, LocalDate settlementDate) {
        // Get this merchant's CAPTURED payments that are not settled yet.
        // Payment-service locks protect its selection transaction. SettlementPayment links below
        // reserve these IDs locally; the refund journal covers refunds after this snapshot.
        List<PaymentSettlementView> capturedPayments = settlementIntegrationGateway.findUnsettledCapturedPayments(merchantId);
        if (capturedPayments.isEmpty()) return Optional.empty();

        // A payment remains CAPTURED while its settlement is being processed, so check the
        // SettlementPayment links to find payments already used by a non-failed settlement.
        // FAILED is passed because payments from failed settlements are allowed to be retried.
        Set<UUID> unavailablePaymentIds = settlementPaymentRepository
                .findPaymentIdsLinkedToNonFailedSettlement(
                        capturedPayments.stream().map(PaymentSettlementView::paymentId).toList(),
                        SettlementStatus.FAILED
                );

        // Keep only new payments, or payments whose previous settlement failed.
        List<PaymentSettlementView> unsettledPayments = capturedPayments.stream()
                .filter(payment -> !unavailablePaymentIds.contains(payment.paymentId()))
                .toList();

        if (unsettledPayments.isEmpty()) return Optional.empty();

        log.info("Processing {} unsettled payments for merchantId: {} on {} date",
                unsettledPayments.size(), merchantId, settlementDate);

        Integer grossAmount = unsettledPayments.stream()
                .map(p -> p.amountUnits())
                .reduce(Integer::sum)
                .orElse(0);

        Money gross = Money.of(grossAmount, unsettledPayments.getFirst().currency());

        int fee = Math.toIntExact(Math.round(gross.getAmountUnits() * FEE_RATE));
        int gst = Math.toIntExact(Math.round(fee * GST_RATE));
        Money feeAmount = Money.of(fee, gross.getCurrency());
        Money gstAmount = Money.of(gst, gross.getCurrency());
        Money refundAmount = Money.of(0, gross.getCurrency());
        Money netAmount = gross.subtract(feeAmount).subtract(gstAmount);

        Settlement settlement = Settlement.builder()
                .merchantId(merchantId)
                .grossAmount(gross)
                .refundAmount(refundAmount)
                .feeAmount(feeAmount)
                .gstAmount(gstAmount)
                .netAmount(netAmount)
                .status(SettlementStatus.CREATED)
                .build();

        settlementRepository.save(settlement);
        Money reservedRefunds = refundSettlementAdjustmentService.reserveForSettlement(settlement, netAmount);
        settlement.setRefundAmount(reservedRefunds);
        settlement.setNetAmount(netAmount.subtract(reservedRefunds));

        try {
            settlement.setTransferInitiatedAt(LocalDateTime.now());
            settlementTransitionService.apply(
                    settlement,
                    SettlementEvent.INITIATE,
                    SettlementActor.SYSTEM
            );

            List<SettlementPayment> links = new ArrayList<>();
            for (PaymentSettlementView payment : unsettledPayments) {
                links.add(SettlementPayment.builder()
                        .id(new SettlementPaymentId(settlement.getId(), payment.paymentId()))
                        .settlement(settlement)
                        .build());
            }
            settlementPaymentRepository.saveAll(links);

            if (settlement.getNetAmount().getAmountUnits() == 0) {
                // The entire payable amount recovered earlier refunds. No zero-value bank transfer.
                settlement.setBankReference("REFUND_OFFSET_" + settlement.getId());
                settlementTransitionService.apply(settlement, SettlementEvent.ACCEPT, SettlementActor.SYSTEM);
                resolveTransfer(settlement, null, null);
                return Optional.empty();
            }

            SettlementBankDetails settlementBankDetails =
                    settlementIntegrationGateway.getSettlementBankDetails(merchantId);
            var request = new BankTransferRequest(settlement.getId(), merchantId, settlement.getNetAmount(),
                    settlementBankDetails.accountNumber(), settlementBankDetails.ifsc());
            settlement.setTransferDestinationFingerprint(destinationFingerprint.fingerprint(request));
            settlement.setNextTransferRetryAt(LocalDateTime.now(ZoneOffset.UTC).plusSeconds(TRANSFER_RETRY_DELAY_SECONDS));
            return Optional.of(request);
        } catch (Exception e) {
            log.error("Settlement failed for settlementId: {} on date: {}", settlement.getId(), settlementDate, e);
            failInitiation(settlement, e);
            return Optional.empty();
        }
    }

    @Transactional
    public Optional<Settlement> claimTransferRetry(UUID settlementId) {
        var candidate = settlementRepository.findByIdForUpdate(settlementId);
        if (candidate.isEmpty()) {
            return Optional.empty();
        }
        var settlement = candidate.get();
        var now = LocalDateTime.now(ZoneOffset.UTC);
        if (settlement.getStatus() != SettlementStatus.INITIATED || settlement.getNextTransferRetryAt() == null
                || settlement.getNextTransferRetryAt().isAfter(now)) {
            return Optional.empty();
        }

        // Delay the next attempt while this worker contacts the bank outside the transaction.
        settlement.setNextTransferRetryAt(now.plusSeconds(TRANSFER_RETRY_DELAY_SECONDS));
        return candidate;
    }

    @Transactional
    public void acceptTransfer(UUID settlementId, String registrationRef) {
        Settlement settlement = settlementRepository.findByIdForUpdate(settlementId)
                .orElseThrow(() -> new ResourceNotFoundException("Settlement", settlementId));
        if (settlement.getStatus() != SettlementStatus.INITIATED) {
            return;
        }
        settlement.setBankReference(registrationRef);
        settlement.setNextTransferRetryAt(null);
        settlementTransitionService.apply(settlement, SettlementEvent.ACCEPT, SettlementActor.BANK);
    }

    @Transactional
    public SettlementStatus resolveTransfer(UUID settlementId, BankSettlementResultRequest result) {
        Settlement settlement = settlementRepository.findByIdForUpdate(settlementId)
                .orElseThrow(() -> new ResourceNotFoundException("Settlement", settlementId));

        // Ask the bank to retry if the registration response has not been saved yet.
        if (settlement.getStatus() == SettlementStatus.INITIATED) {
            return SettlementStatus.INITIATED;
        }
        if (!result.registrationRef().equals(settlement.getBankReference())) {
            throw new ResourceNotFoundException("Settlement", settlementId);
        }

        String errorCode = null;
        if (!result.success()) {
            errorCode = StringUtils.hasText(result.errorCode()) ? result.errorCode() : "BANK_TRANSFER_FAILED";
        }
        resolveTransfer(settlement, errorCode, result.errorDescription());
        return settlement.getStatus();
    }

    private void resolveTransfer(Settlement settlement, String errorCode, String errorDescription) {
        if (settlement.getStatus() != SettlementStatus.PENDING) {
            log.info("Settlement resolved, skipping for id: {}", settlement.getId());
            return;
        }

        UUID settlementId = settlement.getId();
        settlement.setTransferDestinationFingerprint(null);
        if (errorCode == null) {
            settlementTransitionService.apply(settlement, SettlementEvent.COMPLETE, SettlementActor.BANK);
            settlement.setProcessedAt(LocalDateTime.now());
            settlementRepository.save(settlement);// success

            List<SettlementPayment> links = settlementPaymentRepository
                    .findAllWithPaymentBySettlementId(settlementId);

            List<UUID> paymentIds = links.stream()
                    .map(SettlementPayment::getId)
                    .map(SettlementPaymentId::getPaymentId)
                    .toList();
            settlementIntegrationGateway.markSettled(paymentIds);

            log.info("Settlement processed successfully, settlementId: {}", settlement.getId());
            outboxEventPublisher.publish(EventAggregateType.SETTLEMENT, settlementId,
                    "SETTLEMENT_PROCESSED", Map.of(
                            "settlementId", settlement.getId().toString(),
                            "merchantId", settlement.getMerchantId().toString(),
                            "status", settlement.getStatus().name(),
                            "settlementAmount", settlement.getNetAmount().getAmountUnits(),
                            "settlementCurrency", settlement.getNetAmount().getCurrency()
                    ));
        } else { // failed
            settlementTransitionService.apply(
                    settlement,
                    SettlementEvent.FAIL,
                    SettlementActor.BANK
            );
            settlement.setFailureReason(formatFailure(errorCode, errorDescription));
            log.warn("Settlement failed, settlementId: {}", settlement.getId());
            outboxEventPublisher.publish(EventAggregateType.SETTLEMENT, settlementId,
                    "SETTLEMENT_FAILED", Map.of(
                            "settlementId", settlement.getId().toString(),
                            "merchantId", settlement.getMerchantId().toString(),
                            "status", settlement.getStatus().name(),
                            "settlementAmount", settlement.getNetAmount().getAmountUnits(),
                            "settlementCurrency", settlement.getNetAmount().getCurrency()
                    ));
        }

    }

    private void failInitiation(
            Settlement settlement,
            Exception failure
    ) {
        if (settlement.getStatus() != SettlementStatus.FAILED) {
            settlementTransitionService.apply(
                    settlement,
                    SettlementEvent.FAIL,
                    SettlementActor.SYSTEM
            );
        }
        settlement.setFailureReason(formatFailure(
                "TRANSFER_INITIATION_FAILED",
                failure.getMessage()
        ));
    }

    private String formatFailure(String errorCode, String errorDescription) {
        if (errorDescription == null || errorDescription.isBlank()) {
            return errorCode;
        }
        return errorCode + " : " + errorDescription;
    }
}
