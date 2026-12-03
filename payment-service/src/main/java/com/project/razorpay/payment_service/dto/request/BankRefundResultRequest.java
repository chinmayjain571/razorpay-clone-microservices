package com.project.razorpay.payment_service.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record BankRefundResultRequest(
        @NotBlank @Size(max = 100) String processorReference,
        @NotNull Boolean success,
        @Size(max = 100) String bankReference,
        @Size(max = 100) String errorCode,
        @Size(max = 500) String errorDescription
) {}
