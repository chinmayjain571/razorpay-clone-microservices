package com.project.razorpay.operations_service.settlement;

import com.project.razorpay.common_lib.dto.SettlementBankDetails;
import com.project.razorpay.common_lib.entity.Money;
import com.project.razorpay.common_lib.enums.SettlementActor;
import com.project.razorpay.common_lib.enums.SettlementEvent;
import com.project.razorpay.common_lib.enums.SettlementStatus;
import com.project.razorpay.common_lib.exception.ResourceNotFoundException;
import com.project.razorpay.operations_service.dto.BankTransferResult;
import com.project.razorpay.operations_service.entity.Settlement;
import com.project.razorpay.operations_service.entity.SettlementPayment;
import com.project.razorpay.operations_service.entity.SettlementPaymentId;
import com.project.razorpay.operations_service.repository.SettlementPaymentRepository;
import com.project.razorpay.operations_service.repository.SettlementRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@Component
@RequiredArgsConstructor
public class SettlementTransactionExecutor {

    private static final double FEE_RATE = 0.02;
    private static final double GST_RATE = 0.18;

    private final PaymentLookupService paymentLookupService;
    private final SettlementRepository settlementRepository;
    private final SettlementPaymentRepository settlementPaymentRepository;
    private final MerchantLookupService merchantLookupService;
    private final BankTransferProcessor bankTransferProcessor;
    private final SettlementTransitionService settlementTransitionService;
    // Todo: publisher inside it's own db
    private final OutboxEventPublisher outboxEventPublisher;

    @Transactional
    public void processForMerchant(UUID merchantId, LocalDate settlementDate) {
        SettlementBankDetails settlementBankDetails =
                merchantLookupService.getSettlementBankDetailsForUpdate(merchantId);

        // Get this merchant's CAPTURED payments that are not settled yet.
        // The database lock prevents another settlement run from selecting them at the same time.
        List<Payment> capturedPayments = paymentLookupService.findCapturedPaymentsForUpdate(merchantId);
        if (capturedPayments.isEmpty()) return;

        // A payment remains CAPTURED while its settlement is being processed, so check the
        // SettlementPayment links to find payments already used by a non-failed settlement.
        // FAILED is passed because payments from failed settlements are allowed to be retried.
        Set<UUID> unavailablePaymentIds = settlementPaymentRepository
                .findPaymentIdsLinkedToNonFailedSettlement(
                        capturedPayments.stream().map(Payment::getId).toList(),
                        SettlementStatus.FAILED
                );

        // Keep only new payments, or payments whose previous settlement failed.
        List<Payment> unsettledPayments = capturedPayments.stream()
                .filter(payment -> !unavailablePaymentIds.contains(payment.getId()))
                .toList();

        if (unsettledPayments.isEmpty()) return;

        log.info("Processing {} unsettled payments for merchantId: {} on {} date",
                unsettledPayments.size(), merchantId, settlementDate);

        Money gross = unsettledPayments.stream()
                .map(p -> p.getAmount())
                .reduce((money1, money2) -> money1.add(money2))
                .orElseThrow(() -> new IllegalStateException("No payments found"));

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

        try {
            settlement.setTransferInitiatedAt(LocalDateTime.now());
            settlementTransitionService.apply(
                    settlement,
                    SettlementEvent.INITIATE,
                    SettlementActor.SYSTEM
            );

            List<SettlementPayment> links = new ArrayList<>();
            for (Payment payment : unsettledPayments) {
                links.add(SettlementPayment.builder()
                        .id(new SettlementPaymentId(settlement.getId(), payment.getId()))
                        .settlement(settlement)
                        .payment(payment)
                        .build());
            }
            settlementPaymentRepository.saveAll(links);

            BankTransferResult bankTransferResult = bankTransferProcessor.initiate(settlement.getId(), merchantId, netAmount,
                    settlementBankDetails.accountNumber(), settlementBankDetails.ifsc());

            settlement.setBankReference(bankTransferResult.registrationRef());
            settlementTransitionService.apply(
                    settlement,
                    SettlementEvent.ACCEPT,
                    SettlementActor.BANK
            );

        } catch (Exception e) {
            log.error("Settlement failed for settlementId: {} on date: {}", settlement.getId(), settlementDate, e);
            failInitiation(settlement, e);
        }
    }

    @Transactional
    public void resolveTransfer(UUID settlementId,
                                String errorCode, String errorDescription) {

        Settlement settlement = settlementRepository.findByIdForUpdate(settlementId).orElseThrow(
                () -> new ResourceNotFoundException("Settlement", settlementId));

        if (settlement.getStatus() != SettlementStatus.PENDING) {
            log.info("Settlement resolved, skipping for id: {}", settlement.getId());
            return;
        }

        if (errorCode == null) { // success
            LocalDateTime processedAt = LocalDateTime.now();
            List<SettlementPayment> links = settlementPaymentRepository
                    .findAllWithPaymentBySettlementId(settlementId);

            for (SettlementPayment link : links) {
                Payment payment = link.getPayment();
                if (payment.getSettledAt() == null) {
                    payment.setSettledAt(processedAt);
                }
            }

            settlementTransitionService.apply(
                    settlement,
                    SettlementEvent.COMPLETE,
                    SettlementActor.BANK
            );
            settlement.setProcessedAt(processedAt);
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
