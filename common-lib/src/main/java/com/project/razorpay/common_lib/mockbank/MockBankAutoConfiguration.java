package com.project.razorpay.common_lib.mockbank;

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

@AutoConfiguration
@ConditionalOnClass(RestClient.class)
@EnableConfigurationProperties(MockBankTimeoutProperties.class)
public class MockBankAutoConfiguration {

    private static final String SESSION_BREAKER = "mock-bank-session";

    @Bean
    @ConditionalOnMissingBean
    public MockBankRestClientFactory mockBankRestClientFactory(MockBankTimeoutProperties timeouts) {
        return new MockBankRestClientFactory(timeouts);
    }

    @Bean
    @ConditionalOnMissingBean
    public MockBankSessionClient mockBankSessionClient(
            @Value("${BANK_URL}") String bankUrl,
            @Value("${MOCK_BANK_API_KEY:}") String apiKey,
            @Value("${MOCK_BANK_SIGNING_SECRET:}") String signingSecret,
            MockBankRestClientFactory clientFactory,
            ObjectProvider<CircuitBreakerRegistry> registries
    ) {
        var registry = registries.getIfAvailable(CircuitBreakerRegistry::ofDefaults);
        var circuitBreaker = registry.circuitBreaker(SESSION_BREAKER, () ->
                CircuitBreakerConfig.from(registry.getDefaultConfig())
                        .ignoreExceptions(HttpClientErrorException.class)
                        .build());
        return new MockBankSessionClient(bankUrl, apiKey, signingSecret, clientFactory, circuitBreaker);
    }
}
