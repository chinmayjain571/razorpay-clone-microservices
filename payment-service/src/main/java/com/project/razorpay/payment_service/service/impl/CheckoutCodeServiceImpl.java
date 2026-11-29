package com.project.razorpay.payment_service.service.impl;

import com.project.razorpay.common_lib.checkout.CheckoutCodeStore;
import com.project.razorpay.common_lib.dto.CheckoutCodeBinding;
import com.project.razorpay.common_lib.enums.OrderStatus;
import com.project.razorpay.common_lib.exception.BusinessRuleViolationException;
import com.project.razorpay.common_lib.exception.ResourceNotFoundException;
import com.project.razorpay.common_lib.util.RandomizerUtil;
import com.project.razorpay.payment_service.entity.OrderRecord;
import com.project.razorpay.payment_service.repository.OrderRepository;
import com.project.razorpay.payment_service.service.CheckoutCodeService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CheckoutCodeServiceImpl implements CheckoutCodeService {

    private static final Duration CODE_TTL = Duration.ofMinutes(10);

    private final OrderRepository orderRepository;
    private final CheckoutCodeStore checkoutCodeStore;

    @Override
    public String issue(UUID merchantId, UUID orderId) {
        OrderRecord order = orderRepository.findByIdAndMerchantId(orderId, merchantId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderId));
        return issue(order).checkoutCode();
    }

    @Override
    public IssuedCode issue(OrderRecord order) {
        if (order.getOrderStatus() != OrderStatus.CREATED && order.getOrderStatus() != OrderStatus.ATTEMPTED) {
            throw new BusinessRuleViolationException("ORDER_NOT_PAYABLE", "Order cannot accept payment");
        }

        OffsetDateTime now = OffsetDateTime.now();
        Duration remaining = Duration.between(now.toLocalDateTime(), order.getExpiresAt());
        Duration ttl = remaining.compareTo(CODE_TTL) < 0 ? remaining : CODE_TTL;
        if (ttl.toMillis() <= 0) {
            throw new BusinessRuleViolationException("ORDER_EXPIRED", "Order has expired");
        }

        String code = RandomizerUtil.randomBase64(32);
        var binding = new CheckoutCodeBinding(order.getId(), order.getMerchantId());
        if (!checkoutCodeStore.saveIfAbsent(code, binding, ttl)) {
            throw new IllegalStateException("Could not reserve a unique checkout code");
        }
        return new IssuedCode(code, now.toInstant().plus(ttl));
    }
}
