package com.project.razorpay.operations_service.settlement;

import com.project.razorpay.operations_service.dto.BankTransferRequest;
import com.project.razorpay.operations_service.dto.BankTransferResult;

public interface BankTransferProcessor {
    BankTransferResult initiate(BankTransferRequest request);
}
