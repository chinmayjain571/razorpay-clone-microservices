package com.project.razorpay.operations_service.webhook;

import com.project.razorpay.common_lib.dto.WebhookTarget;
import com.project.razorpay.operations_service.client.MerchantServiceClient;
import feign.FeignException;
import feign.RetryableException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class WebhookTargetLookup {

    private final MerchantServiceClient merchantServiceClient;

    @Retry(name = "webhook-target-lookup")
    @CircuitBreaker(name = "webhook-target-lookup")
    public List<WebhookTarget> findTargets(UUID merchantId, String eventType) {
        try {
            return merchantServiceClient.getActiveConfigsForEvent(merchantId, eventType);
        } catch (FeignException ex) {
            // Retry connection failures and HTTP errors that can clear on a later request.
            boolean temporary = switch (ex.status()) {
                case -1 -> ex instanceof RetryableException;
                case 408, 429, 500, 502, 503, 504 -> true;
                default -> false;
            };
            if (temporary) {
                throw new WebhookTargetUnavailableException(ex);
            }
            throw ex;
        }
    }
}
