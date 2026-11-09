package com.project.razorpay.payment_service.service.impl;

import com.project.razorpay.common_lib.enums.RefundStatus;
import com.project.razorpay.common_lib.exception.DuplicateResourceException;
import com.project.razorpay.common_lib.exception.ResourceNotFoundException;
import com.project.razorpay.payment_service.dto.request.RefundRequest;
import com.project.razorpay.payment_service.dto.response.RefundResponse;
import com.project.razorpay.payment_service.mapper.RefundMapper;
import com.project.razorpay.payment_service.processor.RefundProcessor;
import com.project.razorpay.payment_service.refund.RefundTransactionExecutor;
import com.project.razorpay.payment_service.repository.PaymentRepository;
import com.project.razorpay.payment_service.repository.RefundRepository;
import com.project.razorpay.payment_service.service.RefundService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class RefundServiceImpl implements RefundService {
    private final RefundTransactionExecutor transactionExecutor;
    private final RefundProcessor refundProcessor;
    private final PaymentRepository paymentRepository;
    private final RefundRepository refundRepository;
    private final RefundMapper refundMapper;

    @Override
    public RefundResponse requestRefund(UUID merchantId, UUID paymentId, RefundRequest request, String idempotencyKey) {
        RefundResponse refund;
        try {
            refund = transactionExecutor.createRefund(merchantId, paymentId, request, idempotencyKey);
        } catch (DataIntegrityViolationException conflict) {
            // The database enforces merchant/key uniqueness even across different payment locks.
            throw new DuplicateResourceException("REFUND_IDEMPOTENCY_CONFLICT",
                    "The refund request conflicts with an existing idempotency key");
        }
        return refund.status() == RefundStatus.PENDING ? retryInitiation(refund.id()) : refund;
    }

    @Override
    public RefundResponse retryInitiation(UUID refundId) {
        var request = transactionExecutor.prepareInitiation(refundId);
        if (request.isEmpty()) {
            return transactionExecutor.getResponse(refundId);
        }
        try {
            // No database transaction is held during the bank call. refundId is its idempotency identity.
            var result = refundProcessor.initiate(request.get());
            return transactionExecutor.applyInitiationResult(refundId, result);
        } catch (RuntimeException failure) {
            log.warn("Refund initiation unconfirmed; retaining refundId={} for retry", refundId, failure);
            return transactionExecutor.recordUnconfirmedInitiation(refundId);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public RefundResponse getById(UUID merchantId, UUID paymentId, UUID refundId) {
        return refundRepository.findByIdAndPayment_IdAndMerchantId(refundId, paymentId, merchantId)
                .map(refundMapper::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Refund", refundId));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<RefundResponse> listByPayment(UUID merchantId, UUID paymentId, Pageable pageable) {
        paymentRepository.findByIdAndMerchantId(paymentId, merchantId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));
        return refundRepository.findByPayment_IdAndMerchantId(paymentId, merchantId, pageable)
                .map(refundMapper::toResponse);
    }

    @Override
    public void resolveRefund(UUID refundId, boolean success, String bankReference,
                              String errorCode, String errorDescription) {
        transactionExecutor.resolveRefund(refundId, success, bankReference, errorCode, errorDescription);
    }
}
