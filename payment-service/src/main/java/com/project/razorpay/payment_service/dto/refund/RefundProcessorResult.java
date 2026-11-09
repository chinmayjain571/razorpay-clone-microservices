package com.project.razorpay.payment_service.dto.refund;

public sealed interface RefundProcessorResult permits
        RefundProcessorResult.Pending, RefundProcessorResult.Failure {

    record Pending(String processorReference) implements RefundProcessorResult {
    }

    record Failure(String errorCode, String errorDescription) implements RefundProcessorResult {
    }
}
