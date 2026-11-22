package com.project.razorpay.payment_service.controller;

import com.project.razorpay.common_lib.context.MerchantContext;
import com.project.razorpay.payment_service.dto.request.PaymentInitRequest;
import com.project.razorpay.payment_service.dto.response.PaymentResponse;
import com.project.razorpay.payment_service.service.PaymentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

import static com.project.razorpay.common_lib.web.MerchantRequestGuard.withMerchantId;

@RestController
@RequestMapping("/v1/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;
    private final MerchantContext merchantContext;

    @PostMapping
    public ResponseEntity<PaymentResponse> initiate(
            @Valid @RequestBody PaymentInitRequest request,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String idempotencyKey
    ) {
        return withMerchantId(merchantContext, merchantId -> ResponseEntity.status(HttpStatus.CREATED)
                .body(paymentService.initiate(merchantId, request, idempotencyKey)));
    }

    @PostMapping("/{paymentId}/capture")
    public ResponseEntity<PaymentResponse> capture(@PathVariable UUID paymentId) {
        return withMerchantId(merchantContext,
                merchantId -> ResponseEntity.ok(paymentService.capture(merchantId, paymentId)));
    }
}
