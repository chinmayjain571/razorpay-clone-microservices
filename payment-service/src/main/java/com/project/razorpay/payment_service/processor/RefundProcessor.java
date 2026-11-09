package com.project.razorpay.payment_service.processor;

import com.project.razorpay.payment_service.dto.refund.RefundProcessorRequest;
import com.project.razorpay.payment_service.dto.refund.RefundProcessorResult;

public interface RefundProcessor {

    RefundProcessorResult initiate(RefundProcessorRequest request);
}
