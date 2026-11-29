package com.project.razorpay.payment_service.config;

import com.project.razorpay.common_lib.enums.PaymentMethod;
import com.project.razorpay.common_lib.mockbank.MockBankSessionClient;
import com.project.razorpay.payment_service.processor.PaymentProcessor;
import com.project.razorpay.payment_service.processor.strategy.NetBankingPaymentProcessor;
import com.project.razorpay.payment_service.processor.strategy.UpiPaymentProcessor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.util.Map;

@Configuration
@Import(MockBankSessionClient.class)
@RequiredArgsConstructor
public class PaymentProcessorConfig {

    private final NetBankingPaymentProcessor netBankingPaymentProcessor;
    private final UpiPaymentProcessor upiPaymentProcessor;

    @Bean
    public Map<PaymentMethod, PaymentProcessor> paymentProcessorMap() {
        return Map.of(
                PaymentMethod.NETBANKING, netBankingPaymentProcessor,
                PaymentMethod.UPI, upiPaymentProcessor
        );
    }
}
