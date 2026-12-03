package com.project.razorpay.operations_service.settlement;

import com.project.razorpay.operations_service.dto.BankTransferRequest;
import com.project.razorpay.operations_service.dto.BankTransferResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class SettlementTransferService {

    private final SettlementTransactionExecutor transactionExecutor;
    private final SettlementIntegrationGateway integrationGateway;
    private final BankTransferProcessor bankTransferProcessor;
    private final SettlementDestinationFingerprint destinationFingerprint;

    public void retryTransfer(UUID settlementId) {
        var candidate = transactionExecutor.claimTransferRetry(settlementId);
        if (candidate.isEmpty()) {
            return;
        }

        var settlement = candidate.get();
        var bankDetails = integrationGateway.getSettlementBankDetails(settlement.getMerchantId());
        var request = new BankTransferRequest(settlementId, settlement.getMerchantId(), settlement.getNetAmount(),
                bankDetails.accountNumber(), bankDetails.ifsc());
        if (!destinationFingerprint.fingerprint(request).equals(settlement.getTransferDestinationFingerprint())) {
            log.warn("Bank transfer destination could not be matched for settlementId={}", settlementId);
            return;
        }
        submitTransfer(request);
    }

    public void submitTransfer(BankTransferRequest request) {
        BankTransferResult registration;
        try {
            // The settlement and its payment links are committed before contacting the bank.
            registration = bankTransferProcessor.initiate(request); // bank api call
        } catch (RuntimeException ex) {
            // Keep the payments reserved until the bank confirms registration.
            log.warn("Bank transfer registration unconfirmed for settlementId={} ({})",
                    request.settlementId(), ex.getClass().getSimpleName());
            return;
        }
        transactionExecutor.acceptTransfer(request.settlementId(), registration.registrationRef());
    }
}
