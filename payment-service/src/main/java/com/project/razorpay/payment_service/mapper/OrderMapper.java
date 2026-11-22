package com.project.razorpay.payment_service.mapper;

import com.project.razorpay.payment_service.dto.response.OrderResponse;
import com.project.razorpay.payment_service.entity.OrderRecord;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

import java.time.Instant;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
public interface OrderMapper {

    default OrderResponse toResponse(OrderRecord orderRecord) {
        return toResponse(orderRecord, null, null);
    }

    @Mapping(target = "status", source = "orderRecord.orderStatus")
    OrderResponse toResponse(OrderRecord orderRecord, String checkoutCode, Instant checkoutCodeExpiresAt);
}
