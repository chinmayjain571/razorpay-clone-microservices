package com.project.razorpay.operations_service.settlement;

import com.project.razorpay.common_lib.entity.Money;
import com.project.razorpay.operations_service.dto.BankTransferResult;

import java.util.UUID;

public interface BankTransferProcessor {
    BankTransferResult initiate(UUID settlementId, UUID merchantId, Money amount,
                                String bankAccount, String ifsc);
}
