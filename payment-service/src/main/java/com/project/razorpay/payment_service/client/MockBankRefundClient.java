package com.project.razorpay.payment_service.client;

import com.project.razorpay.common_lib.mockbank.MockBankRestClientFactory;
import com.project.razorpay.payment_service.dto.refund.RefundProcessorRequest;
import com.project.razorpay.payment_service.dto.refund.RefundProcessorResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class MockBankRefundClient {

    private final RestClient restClient;
    private final boolean signingConfigured;

    public MockBankRefundClient(
            @Value("${app.mock-bank.refund-base-url:${app.mock-bank.base-url:${MOCK_BANK_URL:http://localhost:8086}}}")
            String bankUrl,
            @Value("${MOCK_BANK_SIGNING_SECRET:}") String signingSecret,
            MockBankRestClientFactory clientFactory
    ) {
        restClient = clientFactory.create(bankUrl, signingSecret);
        signingConfigured = !signingSecret.isBlank();
    }

    public RefundProcessorResult.Pending registerRefund(RefundProcessorRequest request) {
        if (!signingConfigured) {
            throw new IllegalStateException("Mock Bank refund signing secret is not configured");
        }

        // Keep the refund ID from the saved request so retries reuse the same bank registration.
        var registration = restClient.post()
                .uri("/internal/refunds")
                .body(request)
                .retrieve()
                .body(RefundProcessorResult.Pending.class);
        if (registration == null) {
            throw new IllegalStateException("Mock Bank returned an empty refund registration");
        }
        return registration;
    }
}
