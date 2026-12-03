package com.project.razorpay.operations_service.dto;

import com.project.razorpay.common_lib.enums.SettlementStatus;

public record BankSettlementResultResponse(SettlementStatus status) {}
