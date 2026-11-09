package com.project.razorpay.payment_service.mapper;

import com.project.razorpay.payment_service.dto.response.RefundResponse;
import com.project.razorpay.payment_service.entity.Refund;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface RefundMapper {
    @Mapping(target = "paymentId", source = "payment.id")
    RefundResponse toResponse(Refund refund);
}
