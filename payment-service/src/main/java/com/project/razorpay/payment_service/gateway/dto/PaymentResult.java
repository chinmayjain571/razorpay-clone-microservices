package com.project.razorpay.payment_service.gateway.dto;

public sealed interface PaymentResult permits
        PaymentResult.Pending,
        PaymentResult.Failure,
        PaymentResult.Success {

    record Pending(String registrationRef, String bankReference, String redirectUrl) implements PaymentResult {
        public Pending(String registrationRef, String bankReference) {
            this(registrationRef, bankReference, null);
        }

        public Pending(String registrationRef) {
            this(registrationRef, null);
        }
    }
    record Failure(String errorCode, String errorDescription) implements PaymentResult{}
    record Success(String bankReference) implements PaymentResult{}
}
