package com.project.razorpay.payment_service.service.impl;

import com.project.razorpay.common_lib.enums.EventAggregateType;
import com.project.razorpay.common_lib.enums.OrderStatus;
import com.project.razorpay.payment_service.dto.request.CreateOrderRequest;
import com.project.razorpay.payment_service.dto.response.OrderResponse;
import com.project.razorpay.payment_service.entity.OrderRecord;
import com.project.razorpay.payment_service.mapper.OrderMapper;
import com.project.razorpay.payment_service.outbox.OutboxEventPublisher;
import com.project.razorpay.payment_service.repository.OrderRepository;
import com.project.razorpay.payment_service.service.CheckoutCodeService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrderPersistenceService {

    private final OrderRepository orderRepository;
    private final OutboxEventPublisher eventPublisher;
    private final OrderMapper orderMapper;
    private final CheckoutCodeService checkoutCodeService;

    @Transactional
    public OrderResponse persist(UUID merchantId, CreateOrderRequest request, UUID customerId,
                                 int defaultOrderExpiryMinutes) {
        OrderRecord order = OrderRecord.builder()
                .receipt(request.receipt())
                .amount(request.amount())
                .notes(request.notes())
                .merchantId(merchantId)
                .customerId(customerId)
                .orderStatus(OrderStatus.CREATED)
                .expiresAt(request.expiresAt() != null ? request.expiresAt() :
                        LocalDateTime.now().plusMinutes(defaultOrderExpiryMinutes))
                .build();

        order = orderRepository.save(order);

        eventPublisher.publish(EventAggregateType.ORDER, order.getId(), "ORDER_CREATED",
                Map.of("orderId", order.getId(),
                        "merchantId", merchantId.toString(),
                        "orderStatus", order.getOrderStatus().name(),
                        "amountUnits", order.getAmount().getAmountUnits(),
                        "amountCurrency", order.getAmount().getCurrency()
                )
        );

        var checkout = checkoutCodeService.issue(order);
        return orderMapper.toResponse(order, checkout.checkoutCode(), checkout.expiresAt());
    }
}
