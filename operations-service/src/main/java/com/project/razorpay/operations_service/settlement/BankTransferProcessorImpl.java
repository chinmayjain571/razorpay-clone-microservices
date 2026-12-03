package com.project.razorpay.operations_service.settlement;

import com.project.razorpay.operations_service.client.MockBankSettlementClient;
import com.project.razorpay.operations_service.dto.BankTransferRequest;
import com.project.razorpay.operations_service.dto.BankTransferResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class BankTransferProcessorImpl implements BankTransferProcessor {

    private final MockBankSettlementClient bankClient;

    @Override
    public BankTransferResult initiate(BankTransferRequest request) {
        return bankClient.registerTransfer(request);
    }
}
