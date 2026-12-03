package com.project.razorpay.operations_service.controller;

import com.project.razorpay.common_lib.enums.SettlementStatus;
import com.project.razorpay.operations_service.dto.BankSettlementResultRequest;
import com.project.razorpay.operations_service.dto.BankSettlementResultResponse;
import com.project.razorpay.operations_service.settlement.SettlementTransactionExecutor;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class BankSettlementCallbackController {

    private final SettlementTransactionExecutor transactionExecutor;

    @PostMapping("/callbacks/bank/settlements/{settlementId}/result")
    public ResponseEntity<BankSettlementResultResponse> applyResult(
            @PathVariable UUID settlementId, @Valid @RequestBody BankSettlementResultRequest request) {
        SettlementStatus status = transactionExecutor.resolveTransfer(settlementId, request);
        return ResponseEntity.status(status == SettlementStatus.INITIATED ? HttpStatus.CONFLICT : HttpStatus.OK)
                .body(new BankSettlementResultResponse(status));
    }
}
