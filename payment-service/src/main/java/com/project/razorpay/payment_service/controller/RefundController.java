package com.project.razorpay.payment_service.controller;

import com.project.razorpay.common_lib.context.MerchantContext;
import com.project.razorpay.payment_service.dto.request.RefundRequest;
import com.project.razorpay.payment_service.dto.response.RefundResponse;
import com.project.razorpay.payment_service.service.RefundService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/v1/payments/{paymentId}/refunds")
@RequiredArgsConstructor
public class RefundController {
    private final RefundService refundService;
    private final MerchantContext merchantContext;

    @PostMapping
    public ResponseEntity<RefundResponse> create(@PathVariable UUID paymentId,
                                                 @Valid @RequestBody RefundRequest request,
                                                 @RequestHeader("X-Idempotency-Key") String idempotencyKey) {
        return ResponseEntity.accepted().body(refundService.requestRefund(
                merchantContext.getMerchantId(), paymentId, request, idempotencyKey));
    }

    @GetMapping("/{refundId}")
    public ResponseEntity<RefundResponse> getById(@PathVariable UUID paymentId, @PathVariable UUID refundId) {
        return ResponseEntity.ok(refundService.getById(merchantContext.getMerchantId(), paymentId, refundId));
    }

    @GetMapping
    public ResponseEntity<Page<RefundResponse>> list(@PathVariable UUID paymentId,
                                                     @RequestParam(defaultValue = "0") @Min(0) int page,
                                                     @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(refundService.listByPayment(merchantContext.getMerchantId(), paymentId,
                PageRequest.of(page, size, Sort.by("createdAt", "id").descending())));
    }
}
