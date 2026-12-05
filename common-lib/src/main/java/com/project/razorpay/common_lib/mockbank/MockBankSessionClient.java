package com.project.razorpay.common_lib.mockbank;

import com.project.razorpay.common_lib.dto.PaymentProcessorRequest;
import com.project.razorpay.common_lib.dto.PaymentProcessorResponse;
import com.project.razorpay.common_lib.entity.Money;
import com.project.razorpay.common_lib.enums.PaymentMethod;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.URI;
import java.util.UUID;

@Slf4j
public class MockBankSessionClient {

    private final RestClient restClient;
    private final String apiKey;
    private final CircuitBreaker circuitBreaker;

    public MockBankSessionClient(
            String baseUrl,
            String apiKey,
            String signingSecret,
            MockBankRestClientFactory clientFactory,
            CircuitBreaker circuitBreaker
    ) {
        this.apiKey = apiKey;
        this.circuitBreaker = circuitBreaker;
        // Keep Bearer-only deployments working while the bank adds signature verification.
        restClient = clientFactory.create(baseUrl, apiKey, signingSecret);
    }

    public PaymentProcessorResponse openSession(PaymentProcessorRequest request) {
        if (apiKey.isBlank()) {
            log.warn("Mock Bank API key is not configured for paymentId={}", request.paymentId());
            return new PaymentProcessorResponse.Failure("BANK_SESSION_UNAVAILABLE", "Mock Bank could not open the payment page");
        }

        // Forward the card details from Vault so Mock Bank can validate them.
        DemoCardDetails card = request.method() == PaymentMethod.CARD
                ? new DemoCardDetails(request.pan(), request.expiry())
                : null;

        try {
            var bankRequest = new OpenSessionRequest(request.paymentId(), request.method(), request.amount(), card);
            // Let the breaker see HTTP failures before mapping them to payment results.
            var session = circuitBreaker.executeSupplier(() -> restClient.post()
                    .uri("/internal/bank-sessions")
                    .body(bankRequest)
                    .retrieve()
                    .body(OpenSessionResponse.class));

            if (session == null || session.sessionId() == null || !isBrowserUrl(session.redirectUrl())) {
                log.warn("Mock Bank returned an invalid session for paymentId={}", request.paymentId());
                return new PaymentProcessorResponse.Failure("INVALID_BANK_SESSION", "Mock Bank returned an invalid session");
            }

            // The session ID is the processor reference. The bank can supply a bank reference on approval.
            return new PaymentProcessorResponse.Pending(session.sessionId().toString(), null, session.redirectUrl().toString());
        } catch (RestClientException | CallNotPermittedException ex) {
            if (request.method() == PaymentMethod.CARD && ex instanceof RestClientResponseException response
                    && response.getStatusCode().value() == 422) {
                return new PaymentProcessorResponse.Failure("CARD_DECLINED", "Mock Bank could not verify the demo card");
            }
            log.warn("Mock Bank session request failed for paymentId={} ({})", request.paymentId(), ex.getClass().getSimpleName());
            return new PaymentProcessorResponse.Failure("BANK_SESSION_UNAVAILABLE", "Mock Bank could not open the payment page");
        }
    }

    private static boolean isBrowserUrl(URI url) {
        return url != null && url.getHost() != null && url.getUserInfo() == null
                && ("http".equalsIgnoreCase(url.getScheme()) || "https".equalsIgnoreCase(url.getScheme()));
    }

    private record OpenSessionRequest(UUID paymentId, PaymentMethod method, Money amount,
                                      @JsonInclude(JsonInclude.Include.NON_NULL) DemoCardDetails card) {}

    private record DemoCardDetails(String number, String expiry) {
        @Override
        public String toString() {
            return "DemoCardDetails[redacted]";
        }
    }

    private record OpenSessionResponse(UUID sessionId, URI redirectUrl) {}
}
