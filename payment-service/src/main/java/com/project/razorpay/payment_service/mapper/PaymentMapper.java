package com.project.razorpay.payment_service.mapper;

import com.project.razorpay.common_lib.enums.PaymentMethod;
import com.project.razorpay.common_lib.enums.PaymentStatus;
import com.project.razorpay.payment_service.dto.response.PaymentResponse;
import com.project.razorpay.payment_service.entity.Payment;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.Named;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, imports = PaymentStatus.class)
public interface PaymentMapper {

    @Mapping(target = "orderId", source = "order.id")
    @Mapping(target = "methodDetails", source = "payment", qualifiedByName = "publicMethodDetails")
    @Mapping(target = "redirectUrl",
            expression = "java(payment.getStatus() == PaymentStatus.AUTHORIZING ? payment.getRedirectUrl() : null)")
    PaymentResponse toResponse(Payment payment);

    @Mapping(target = "orderId", source = "order.id")
    List<PaymentResponse> toResponseList(List<Payment> paymentList);

    @Named("publicMethodDetails")
    default Map<String, Object> publicMethodDetails(Payment payment) {
        if (payment.getMethodDetails() == null) {
            return null;
        }

        var details = new LinkedHashMap<>(payment.getMethodDetails());
        if (payment.getMethod() == PaymentMethod.CARD) {
            // Keep the Vault token internal to payment processing.
            details.remove("token");
        }
        return details;
    }

}
