package com.project.razorpay.payment_service.controller;

import com.project.razorpay.common_lib.enums.PaymentStatus;
import com.project.razorpay.common_lib.exception.BusinessRuleViolationException;
import com.project.razorpay.payment_service.dto.request.BankAuthorizationResultRequest;
import com.project.razorpay.payment_service.dto.response.BankAuthorizationResultResponse;
import com.project.razorpay.payment_service.service.PaymentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/callbacks/bank/payments")
@RequiredArgsConstructor
public class MockBankCallbackController {

    private final PaymentService paymentService;

    @PostMapping("/{paymentId}/authorization-result")
    public BankAuthorizationResultResponse applyAuthorizationResult(
            @PathVariable UUID paymentId, @Valid @RequestBody BankAuthorizationResultRequest request) {
        if (request.approved() && (request.bankReference() == null || request.bankReference().isBlank())) {
            throw new BusinessRuleViolationException("BANK_REFERENCE_REQUIRED",
                    "Bank reference is required for an approved payment");
        }

        PaymentStatus status = paymentService.resolveAuthorization(paymentId, request.sessionId(),
                request.approved(), request.bankReference(), request.errorCode(), request.errorDescription());
        return new BankAuthorizationResultResponse(status);
    }
}
