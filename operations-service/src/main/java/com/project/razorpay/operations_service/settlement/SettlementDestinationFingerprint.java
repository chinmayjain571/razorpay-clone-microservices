package com.project.razorpay.operations_service.settlement;

import com.project.razorpay.common_lib.util.SignerUtil;
import com.project.razorpay.operations_service.dto.BankTransferRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class SettlementDestinationFingerprint {

    private final SignerUtil signer;
    private final String secret;

    SettlementDestinationFingerprint(SignerUtil signer,
                                     @Value("${MOCK_BANK_SIGNING_SECRET:}") String secret) {
        this.signer = signer;
        this.secret = secret;
    }

    String fingerprint(BankTransferRequest request) {
        if (secret.isBlank() || request.bankAccount() == null || request.bankAccount().isBlank()
                || request.ifsc() == null || request.ifsc().isBlank()) {
            throw new IllegalStateException("Settlement destination or bank signing secret is missing");
        }

        // Compare the original payout destination on retry without saving the account number.
        return signer.sign("settlement-destination\n" + request.settlementId() + "\n"
                + request.bankAccount().length() + ":" + request.bankAccount() + request.ifsc(), secret);
    }
}
