package com.project.razorpay.operations_service.client;

import com.project.razorpay.common_lib.mockbank.MockBankRestClientFactory;
import com.project.razorpay.operations_service.dto.BankTransferRequest;
import com.project.razorpay.operations_service.dto.BankTransferResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class MockBankSettlementClient {

    private static final int MAX_REFERENCE_LENGTH = 50;

    private final RestClient restClient;
    private final boolean signingConfigured;

    public MockBankSettlementClient(
            @Value("${app.mock-bank.settlement-base-url:${app.mock-bank.base-url:${MOCK_BANK_URL:http://localhost:8086}}}")
            String bankUrl,
            @Value("${MOCK_BANK_SIGNING_SECRET:}") String signingSecret,
            MockBankRestClientFactory clientFactory
    ) {
        restClient = clientFactory.create(bankUrl, signingSecret);
        signingConfigured = !signingSecret.isBlank();
    }

    public BankTransferResult registerTransfer(BankTransferRequest request) {
        if (!signingConfigured) {
            throw new IllegalStateException("Mock Bank settlement signing secret is not configured");
        }

        var registration = restClient.post()
                .uri("/internal/settlements")
                .body(request)
                .retrieve()
                .body(BankTransferResult.class);
        if (registration == null || registration.registrationRef() == null
                || registration.registrationRef().isBlank()
                || registration.registrationRef().length() > MAX_REFERENCE_LENGTH) {
            throw new IllegalStateException("Mock Bank returned an invalid settlement registration reference");
        }
        return registration;
    }
}
