package com.project.razorpay.operations_service.dto;

import com.project.razorpay.common_lib.entity.Money;

import java.util.UUID;

public record BankTransferRequest(
        UUID settlementId,
        UUID merchantId,
        Money amount,
        String bankAccount,
        String ifsc
) {
    @Override
    public String toString() {
        return "BankTransferRequest[settlementId=" + settlementId + "]";
    }
}
