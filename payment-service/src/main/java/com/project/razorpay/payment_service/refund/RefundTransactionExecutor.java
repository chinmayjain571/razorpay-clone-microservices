package com.project.razorpay.payment_service.refund;

import com.project.razorpay.common_lib.entity.Money;
import com.project.razorpay.common_lib.enums.*;
import com.project.razorpay.common_lib.exception.BusinessRuleViolationException;
import com.project.razorpay.common_lib.exception.DuplicateResourceException;
import com.project.razorpay.common_lib.exception.ResourceNotFoundException;
import com.project.razorpay.payment_service.dto.refund.RefundProcessorRequest;
import com.project.razorpay.payment_service.dto.refund.RefundProcessorResult;
import com.project.razorpay.payment_service.dto.request.BankRefundResultRequest;
import com.project.razorpay.payment_service.dto.request.RefundRequest;
import com.project.razorpay.payment_service.dto.response.RefundResponse;
import com.project.razorpay.payment_service.entity.Payment;
import com.project.razorpay.payment_service.entity.Refund;
import com.project.razorpay.payment_service.mapper.RefundMapper;
import com.project.razorpay.payment_service.outbox.OutboxEventPublisher;
import com.project.razorpay.payment_service.repository.PaymentRepository;
import com.project.razorpay.payment_service.repository.RefundRepository;
import com.project.razorpay.payment_service.statemachine.PaymentTransitionService;
import com.project.razorpay.payment_service.statemachine.RefundTransitionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/** Keeps database transactions separate from calls to the bank. */
@Component
@RequiredArgsConstructor
public class RefundTransactionExecutor {
    private static final Set<RefundStatus> RESERVED_STATUSES =
            EnumSet.of(RefundStatus.PENDING, RefundStatus.PROCESSING, RefundStatus.PROCESSED);

    private final PaymentRepository paymentRepository;
    private final RefundRepository refundRepository;
    private final RefundMapper refundMapper;
    private final RefundTransitionService refundTransitionService;
    private final PaymentTransitionService paymentTransitionService;
    private final OutboxEventPublisher eventPublisher;

    @Transactional
    public RefundResponse createRefund(UUID merchantId, UUID paymentId, RefundRequest request, String idempotencyKey) {
        validateRequest(request, idempotencyKey);
        Payment payment = paymentRepository.findByIdAndMerchantIdForUpdate(paymentId, merchantId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));

        Optional<Refund> replay = refundRepository.findByMerchantIdAndIdempotencyKey(merchantId, idempotencyKey);
        if (replay.isPresent()) {
            Refund existing = replay.get();
            if (!existing.getPayment().getId().equals(paymentId)
                    || existing.getReason() != request.reason()
                    || !Objects.equals(notes(existing.getNotes()), notes(request.notes()))) {
                throw new DuplicateResourceException("REFUND_IDEMPOTENCY_CONFLICT",
                        "This idempotency key was used for a different refund request");
            }
            return refundMapper.toResponse(existing);
        }

        Optional<Refund> reserved = refundRepository.findFirstByPayment_IdAndStatusIn(paymentId, RESERVED_STATUSES);
        if (reserved.isPresent()) {
            // Cancelling an order must not create another refund for a returned item.
            if (request.reason() == RefundReason.ORDER_CANCELLED) {
                return refundMapper.toResponse(reserved.get());
            }
            throw new DuplicateResourceException("REFUND_ALREADY_REQUESTED",
                    "A full refund already exists for this payment: " + reserved.get().getId());
        }
        if (payment.getStatus() != PaymentStatus.CAPTURED && payment.getStatus() != PaymentStatus.SETTLED) {
            throw new BusinessRuleViolationException("PAYMENT_NOT_REFUNDABLE",
                    "Full refund requires a captured payment; current status: " + payment.getStatus());
        }
        if (payment.getBankReference() == null || payment.getBankReference().isBlank()) {
            throw new BusinessRuleViolationException("PAYMENT_BANK_REFERENCE_MISSING",
                    "The original bank transaction reference is required for a refund");
        }
        if (payment.getAmount() == null || payment.getAmount().getAmountUnits() <= 0
                || payment.getAmount().getCurrency() == null || payment.getAmount().getCurrency().isBlank()) {
            throw new BusinessRuleViolationException("INVALID_REFUND_AMOUNT", "The captured amount must be positive");
        }

        Refund refund = refundRepository.save(Refund.builder()
                .payment(payment)
                .merchantId(merchantId)
                .amount(Money.of(payment.getAmount().getAmountUnits(), payment.getAmount().getCurrency()))
                .reason(request.reason())
                .idempotencyKey(idempotencyKey)
                .notes(new LinkedHashMap<>(notes(request.notes())))
                .build());
        refundTransitionService.apply(refund, RefundEvent.CREATE, RefundActor.MERCHANT);
        publish(refund, "REFUND_CREATED");
        return refundMapper.toResponse(refund);
    }

    @Transactional(readOnly = true)
    public Optional<RefundProcessorRequest> prepareInitiation(UUID refundId) {
        Refund refund = findRefund(refundId);
        if (refund.getStatus() != RefundStatus.PENDING) {
            return Optional.empty();
        }
        Payment payment = refund.getPayment();
        return Optional.of(new RefundProcessorRequest(refund.getId(), payment.getId(), payment.getBankReference(),
                payment.getProcessorReference(), refund.getAmount(), payment.getMethod()));
    }

    @Transactional
    public RefundResponse applyInitiationResult(UUID refundId, RefundProcessorResult result) {
        Refund refund = refundRepository.findByIdForUpdate(refundId)
                .orElseThrow(() -> new ResourceNotFoundException("Refund", refundId));
        if (refund.getStatus() != RefundStatus.PENDING) {
            return refundMapper.toResponse(refund);
        }
        switch (result) {
            case RefundProcessorResult.Pending pending -> {
                if (pending.processorReference() == null || pending.processorReference().isBlank()
                        || pending.processorReference().length() > 100) {
                    throw new BusinessRuleViolationException("INVALID_REFUND_PROCESSOR_REFERENCE",
                            "Bank acceptance must include a valid refund registration reference");
                }
                refund.setProcessorReference(pending.processorReference());
                refund.setProcessingAt(LocalDateTime.now());
                refund.setErrorCode(null);
                refund.setErrorDescription(null);
                refundTransitionService.apply(refund, RefundEvent.SUBMIT, RefundActor.BANK);
                publish(refund, "REFUND_PROCESSING");
            }
            case RefundProcessorResult.Failure failure -> fail(refund, failure.errorCode(), failure.errorDescription());
        }
        return refundMapper.toResponse(refund);
    }

    @Transactional
    public RefundResponse recordUnconfirmedInitiation(UUID refundId) {
        Refund refund = refundRepository.findByIdForUpdate(refundId)
                .orElseThrow(() -> new ResourceNotFoundException("Refund", refundId));
        if (refund.getStatus() == RefundStatus.PENDING) {
            // A lost response does not prove rejection. Retry the SAME refundId at the bank.
            refund.setErrorCode("REFUND_INITIATION_UNCONFIRMED");
            refund.setErrorDescription("Bank acceptance is unconfirmed; retrying with the same refund identity");
        }
        return refundMapper.toResponse(refund);
    }

    @Transactional
    public RefundStatus resolveRefund(UUID paymentId, UUID refundId, BankRefundResultRequest result) {
        refundRepository.findPaymentIdById(refundId)
                .filter(paymentId::equals)
                .orElseThrow(() -> new ResourceNotFoundException("Refund", refundId));
        // No order is modified here. All aggregate writers acquire Payment before Refund.
        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));
        Refund refund = refundRepository.findByIdForUpdate(refundId)
                .orElseThrow(() -> new ResourceNotFoundException("Refund", refundId));
        // A signed result can arrive before the bank's registration response is saved.
        if (refund.getStatus() == RefundStatus.PENDING && refund.getProcessorReference() == null) {
            refund.setProcessorReference(result.processorReference());
        } else if (!result.processorReference().equals(refund.getProcessorReference())) {
            throw new ResourceNotFoundException("Refund", refundId);
        }
        if (refund.getStatus() == RefundStatus.PROCESSED || refund.getStatus() == RefundStatus.FAILED) {
            return refund.getStatus();
        }
        if (result.success()) {
            String bankReference = result.bankReference();
            if (bankReference == null || bankReference.isBlank() || bankReference.length() > 100) {
                throw new BusinessRuleViolationException("REFUND_BANK_REFERENCE_REQUIRED",
                        "Successful refund confirmation requires a valid bank reference");
            }
            paymentTransitionService.apply(payment, PaymentEvent.REFUND_COMPLETE);
            payment.setRefundedAt(LocalDateTime.now());
            refund.setBankReference(bankReference);
            refund.setProcessedAt(LocalDateTime.now());
            refund.setErrorCode(null);
            refund.setErrorDescription(null);
            refundTransitionService.apply(refund, RefundEvent.COMPLETE, RefundActor.BANK);
            publish(refund, "REFUND_PROCESSED");
            // Preserve Payment.bankReference: it identifies the ORIGINAL payment.
        } else {
            fail(refund, result.errorCode(), result.errorDescription());
        }
        return refund.getStatus();
    }

    @Transactional(readOnly = true)
    public RefundResponse getResponse(UUID refundId) {
        return refundMapper.toResponse(findRefund(refundId));
    }

    private Refund findRefund(UUID refundId) {
        return refundRepository.findById(refundId)
                .orElseThrow(() -> new ResourceNotFoundException("Refund", refundId));
    }

    private void fail(Refund refund, String errorCode, String errorDescription) {
        refund.setErrorCode(limit(errorCode == null ? "REFUND_BANK_REJECTED" : errorCode, 100));
        refund.setErrorDescription(limit(errorDescription, 500));
        refund.setFailedAt(LocalDateTime.now());
        refundTransitionService.apply(refund, RefundEvent.FAIL, RefundActor.BANK);
        publish(refund, "REFUND_FAILED");
    }

    private void publish(Refund refund, String eventType) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("refundId", refund.getId().toString());
        payload.put("paymentId", refund.getPayment().getId().toString());
        payload.put("orderId", refund.getPayment().getOrder().getId().toString());
        payload.put("merchantId", refund.getMerchantId().toString());
        payload.put("refundStatus", refund.getStatus().name());
        payload.put("paymentStatus", refund.getPayment().getStatus().name());
        payload.put("reason", refund.getReason().name());
        payload.put("amountUnits", refund.getAmount().getAmountUnits());
        payload.put("amountCurrency", refund.getAmount().getCurrency());
        if (refund.getBankReference() != null) payload.put("bankReference", refund.getBankReference());
        if (refund.getProcessorReference() != null) payload.put("processorReference", refund.getProcessorReference());
        if (refund.getErrorCode() != null) payload.put("errorCode", refund.getErrorCode());
        if (refund.getErrorDescription() != null) payload.put("errorDescription", refund.getErrorDescription());
        eventPublisher.publish(EventAggregateType.REFUND, refund.getId(), eventType, payload);
    }

    private void validateRequest(RefundRequest request, String key) {
        if (request == null || request.reason() == null) {
            throw new BusinessRuleViolationException("REFUND_REASON_REQUIRED", "A refund reason is required");
        }
        if (key == null || key.isBlank() || key.length() > 100) {
            throw new BusinessRuleViolationException("REFUND_IDEMPOTENCY_KEY_REQUIRED",
                    "Provide an X-Idempotency-Key between 1 and 100 characters");
        }
        if (request.notes() != null && request.notes().size() > 20) {
            throw new BusinessRuleViolationException("REFUND_NOTES_LIMIT", "At most 20 notes are supported");
        }
    }

    private Map<String, Object> notes(Map<String, Object> notes) {
        return notes == null ? Map.of() : notes;
    }

    private String limit(String value, int maxLength) {
        return value == null || value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
