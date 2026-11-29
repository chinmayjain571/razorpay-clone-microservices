package com.project.razorpay.common_lib.mockbank;

import com.project.razorpay.common_lib.dto.PaymentProcessorRequest;
import com.project.razorpay.common_lib.dto.PaymentProcessorResponse;
import com.project.razorpay.common_lib.entity.Money;
import com.project.razorpay.common_lib.enums.PaymentMethod;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;

@Slf4j
public class MockBankSessionClient {

    private final RestClient restClient;
    private final String apiKey;

    public MockBankSessionClient(
            @Value("${app.mock-bank.base-url:${MOCK_BANK_URL:http://localhost:8086}}") String baseUrl,
            @Value("${MOCK_BANK_API_KEY:}") String apiKey
    ) {
        this.apiKey = apiKey;
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(3));
        restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    public PaymentProcessorResponse openSession(PaymentProcessorRequest request) {
        if (apiKey.isBlank()) {
            log.warn("Mock Bank API key is not configured for paymentId={}", request.paymentId());
            return new PaymentProcessorResponse.Failure("BANK_SESSION_UNAVAILABLE", "Mock Bank could not open the payment page");
        }

        try {
            // The demo bank only needs the payment ID, method and amount to open its page.
            var bankRequest = new OpenSessionRequest(request.paymentId(), request.method(), request.amount());
            var session = restClient.post()
                    .uri("/internal/bank-sessions")
                    // This key stays on the backend call. The browser only receives the page URL.
                    .headers(headers -> headers.setBearerAuth(apiKey))
                    .body(bankRequest)
                    .retrieve()
                    .body(OpenSessionResponse.class);

            if (session == null || session.sessionId() == null || !isBrowserUrl(session.redirectUrl())) {
                log.warn("Mock Bank returned an invalid session for paymentId={}", request.paymentId());
                return new PaymentProcessorResponse.Failure("INVALID_BANK_SESSION", "Mock Bank returned an invalid session");
            }

            // The session ID is the processor reference. The bank can supply a bank reference on approval.
            return new PaymentProcessorResponse.Pending(session.sessionId().toString(), null, session.redirectUrl().toString());
        } catch (RestClientException ex) {
            log.warn("Mock Bank session request failed for paymentId={} ({})", request.paymentId(), ex.getClass().getSimpleName());
            return new PaymentProcessorResponse.Failure("BANK_SESSION_UNAVAILABLE", "Mock Bank could not open the payment page");
        }
    }

    private static boolean isBrowserUrl(URI url) {
        return url != null && url.getHost() != null && url.getUserInfo() == null
                && ("http".equalsIgnoreCase(url.getScheme()) || "https".equalsIgnoreCase(url.getScheme()));
    }

    private record OpenSessionRequest(UUID paymentId, PaymentMethod method, Money amount) {}

    private record OpenSessionResponse(UUID sessionId, URI redirectUrl) {}
}
