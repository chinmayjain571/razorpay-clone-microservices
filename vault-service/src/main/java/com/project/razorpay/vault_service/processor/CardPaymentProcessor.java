package com.project.razorpay.vault_service.processor;

import com.project.razorpay.common_lib.dto.PaymentProcessorRequest;
import com.project.razorpay.common_lib.dto.PaymentProcessorResponse;
import com.project.razorpay.common_lib.mockbank.MockBankSessionClient;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

@Component
@Slf4j
@RequiredArgsConstructor
public class CardPaymentProcessor {

    public static final String PAN_CARD_DECLINED = "4000000000000002";
    public static final String PAN_CARD_EXPIRED = "4000000000000069";

    private final MockBankSessionClient mockBankSessionClient;

    @Bulkhead(name = "vault-card-processor", type = Bulkhead.Type.THREADPOOL)
    public CompletableFuture<PaymentProcessorResponse> charge(PaymentProcessorRequest request) {
        String pan = request.pan();

        if (PAN_CARD_DECLINED.equals(pan)) {
            log.warn("Card declined");
            return CompletableFuture.completedFuture(
                    new PaymentProcessorResponse.Failure("CARD_DECLINED", "Card declined by bank")
            );
        }

        if (PAN_CARD_EXPIRED.equals(pan)) {
            log.warn("Pan card has expired");
            return CompletableFuture.completedFuture(
                    new PaymentProcessorResponse.Failure("CARD_EXPIRED", "Card has expired")
            );
        }

        return CompletableFuture.completedFuture(mockBankSessionClient.openSession(request));
    }
}
