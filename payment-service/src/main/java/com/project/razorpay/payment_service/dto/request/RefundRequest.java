package com.project.razorpay.payment_service.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.project.razorpay.common_lib.enums.RefundReason;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Map;

/** V1 refunds the complete captured payment; the amount is read from the payment. */
public record RefundRequest(
        @NotNull RefundReason reason,
        @Size(max = 20) Map<String, Object> notes
) {
    @JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unsupported refund field: " + name
                + ". Only reason and notes are accepted; V1 refunds the full captured amount.");
    }
}
