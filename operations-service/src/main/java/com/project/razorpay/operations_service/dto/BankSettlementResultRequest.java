package com.project.razorpay.operations_service.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record BankSettlementResultRequest(
        @NotBlank @Size(max = 50) String registrationRef,
        @NotNull Boolean success,
        @Size(max = 100) String errorCode,
        @Size(max = 150) String errorDescription
) {}
