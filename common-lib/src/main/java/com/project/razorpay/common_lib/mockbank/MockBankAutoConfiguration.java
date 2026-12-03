package com.project.razorpay.common_lib.mockbank;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.RestClient;

@AutoConfiguration
@ConditionalOnClass(RestClient.class)
@EnableConfigurationProperties(MockBankTimeoutProperties.class)
public class MockBankAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public MockBankRestClientFactory mockBankRestClientFactory(MockBankTimeoutProperties timeouts) {
        return new MockBankRestClientFactory(timeouts);
    }

    @Bean
    @ConditionalOnMissingBean
    public MockBankSessionClient mockBankSessionClient(
            @Value("${app.mock-bank.base-url:${MOCK_BANK_URL:http://localhost:8086}}") String baseUrl,
            @Value("${MOCK_BANK_API_KEY:}") String apiKey,
            @Value("${MOCK_BANK_SIGNING_SECRET:}") String signingSecret,
            MockBankRestClientFactory clientFactory
    ) {
        return new MockBankSessionClient(baseUrl, apiKey, signingSecret, clientFactory);
    }
}
