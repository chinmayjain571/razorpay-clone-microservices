package com.project.razorpay.merchant_service.controller;

import com.project.razorpay.common_lib.context.MerchantContext;
import com.project.razorpay.merchant_service.dto.request.UpdateWebhookConfigRequest;
import com.project.razorpay.merchant_service.dto.response.CheckoutReturnUrlResponse;
import com.project.razorpay.merchant_service.dto.response.WebhookConfigResponse;
import com.project.razorpay.merchant_service.service.WebhookConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

import static com.project.razorpay.common_lib.web.MerchantRequestGuard.withMerchantId;

@RestController
@RequestMapping("/v1/merchants/webhooks")
@RequiredArgsConstructor
public class WebhookConfigController {

    private final WebhookConfigService webhookConfigService;
    private final MerchantContext merchantContext;

    @PostMapping
    public ResponseEntity<WebhookConfigResponse> create(@Valid @RequestBody UpdateWebhookConfigRequest request) {
        return ResponseEntity.ok(webhookConfigService.create(merchantContext.getMerchantId(), request));
    }

    @GetMapping
    public ResponseEntity<List<WebhookConfigResponse>> list() {
        return ResponseEntity.ok(webhookConfigService.list(merchantContext.getMerchantId()));
    }

    @GetMapping("/checkout-return-url")
    public ResponseEntity<CheckoutReturnUrlResponse> getCheckoutReturnUrl() {
        return withMerchantId(merchantContext, merchantId -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new CheckoutReturnUrlResponse(webhookConfigService.getCheckoutReturnUrl(merchantId))));
    }

    @GetMapping("/{id}")
    public ResponseEntity<WebhookConfigResponse> getById(@PathVariable UUID id) {
        return ResponseEntity.ok(webhookConfigService.getById(merchantContext.getMerchantId(), id));
    }

    @PutMapping("/{id}")
    public ResponseEntity<WebhookConfigResponse> update(@PathVariable UUID id,
                                                        @Valid @RequestBody UpdateWebhookConfigRequest request) {
        return ResponseEntity.ok(webhookConfigService.update(merchantContext.getMerchantId(), id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        webhookConfigService.delete(merchantContext.getMerchantId(), id);
        return ResponseEntity.noContent().build();
    }
}
