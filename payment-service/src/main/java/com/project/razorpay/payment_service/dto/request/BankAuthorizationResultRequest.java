package com.project.razorpay.payment_service.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record BankAuthorizationResultRequest(
        @NotNull UUID sessionId,
        @NotNull Boolean approved,
        @Size(max = 100) String bankReference,
        @Size(max = 100) String errorCode,
        @Size(max = 255) String errorDescription
) {
}
