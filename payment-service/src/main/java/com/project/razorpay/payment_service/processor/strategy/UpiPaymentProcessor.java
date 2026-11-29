package com.project.razorpay.payment_service.processor.strategy;

import com.project.razorpay.common_lib.dto.PaymentProcessorRequest;
import com.project.razorpay.common_lib.dto.PaymentProcessorResponse;
import com.project.razorpay.common_lib.mockbank.MockBankSessionClient;
import com.project.razorpay.payment_service.processor.PaymentProcessor;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

@Component
@RequiredArgsConstructor
public class UpiPaymentProcessor implements PaymentProcessor {

    private final MockBankSessionClient mockBankSessionClient;

    @Override
    @Bulkhead(name = "payment-upi-processor", type = Bulkhead.Type.THREADPOOL)
    public CompletableFuture<PaymentProcessorResponse> charge(PaymentProcessorRequest request) {
        final String VPA_CODE_FAIL = "fail@okaxis";

        String vpa = request.methodDetails() != null && request.methodDetails().get("vpa") != null
                ? request.methodDetails().get("vpa").toString()
                : null;

        // simulation
        if (VPA_CODE_FAIL.equals(vpa)) {
            return CompletableFuture.completedFuture(
                    new PaymentProcessorResponse.Failure(
                            "UPI_REJECTED",
                            "Bank rejected the transaction registration"
                    )
            );
        }

        return CompletableFuture.completedFuture(mockBankSessionClient.openSession(request));
    }
}
