package com.project.razorpay.payment_service.processor.strategy;

import com.project.razorpay.common_lib.dto.PaymentProcessorRequest;
import com.project.razorpay.common_lib.dto.PaymentProcessorResponse;
import com.project.razorpay.common_lib.util.RandomizerUtil;
import com.project.razorpay.payment_service.processor.PaymentProcessor;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

@Component
public class NetBankingPaymentProcessor implements PaymentProcessor {
    @Override
    @Bulkhead(name = "payment-net-banking-processor", type = Bulkhead.Type.THREADPOOL)
    public CompletableFuture<PaymentProcessorResponse> charge(PaymentProcessorRequest request) {

        final String BANK_CODE_FAIL = "BANK_CODE_FAIL";

        String bankCode = request.methodDetails() != null && request.methodDetails().get("bank") != null
                ? request.methodDetails().get("bank").toString()
                : null;

        // simulation
        if (BANK_CODE_FAIL.equals(bankCode)) {
            return CompletableFuture.completedFuture(
                    new PaymentProcessorResponse.Failure(
                            "BANK_REJECTED",
                            "Bank rejected the transaction registration"
                    )
            );
        }

        String processorRef = "NBK_PROCESSOR_"+ RandomizerUtil.randomBase64(16);
        String bankRef = "BANK_REF_" + RandomizerUtil.randomBase64(16);
        String redirectUrl = "https://netbanking.indianbank.bank.in/";

        return CompletableFuture.completedFuture(new PaymentProcessorResponse.Pending(processorRef, bankRef, redirectUrl));
    }
}
