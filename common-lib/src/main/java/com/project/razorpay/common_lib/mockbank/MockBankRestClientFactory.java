package com.project.razorpay.common_lib.mockbank;

import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

public final class MockBankRestClientFactory {

    private final MockBankTimeoutProperties timeouts;

    public MockBankRestClientFactory(MockBankTimeoutProperties timeouts) {
        this.timeouts = timeouts;
    }

    public RestClient create(String baseUrl, String apiKey, String signingSecret) {
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(timeouts.connectTimeout());
        requestFactory.setReadTimeout(timeouts.readTimeout());

        var builder = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory);
        // Use the shared bank key when it is configured.
        if (!apiKey.isBlank()) {
            builder.defaultHeaders(headers -> headers.setBearerAuth(apiKey));
        }
        if (!signingSecret.isBlank()) {
            // Sign each request just before sending it to the bank.
            builder.requestInterceptor(new MockBankRequestSigner(signingSecret));
        }
        return builder.build();
    }
}
