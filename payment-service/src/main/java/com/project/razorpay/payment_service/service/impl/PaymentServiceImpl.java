package com.project.razorpay.payment_service.service.impl;

import com.project.razorpay.common_lib.enums.EventAggregateType;
import com.project.razorpay.common_lib.enums.OrderStatus;
import com.project.razorpay.common_lib.enums.PaymentEvent;
import com.project.razorpay.common_lib.enums.PaymentStatus;
import com.project.razorpay.common_lib.exception.BusinessRuleViolationException;
import com.project.razorpay.common_lib.exception.ResourceNotFoundException;
import com.project.razorpay.payment_service.dto.request.PaymentInitRequest;
import com.project.razorpay.payment_service.dto.response.PaymentResponse;
import com.project.razorpay.payment_service.dto.response.PaymentStatusResponse;
import com.project.razorpay.payment_service.entity.OrderRecord;
import com.project.razorpay.payment_service.entity.Payment;
import com.project.razorpay.payment_service.gateway.PaymentGatewayRouter;
import com.project.razorpay.payment_service.gateway.dto.PaymentRequest;
import com.project.razorpay.payment_service.gateway.dto.PaymentResult;
import com.project.razorpay.payment_service.mapper.PaymentMapper;
import com.project.razorpay.payment_service.outbox.OutboxEventPublisher;
import com.project.razorpay.payment_service.repository.OrderRepository;
import com.project.razorpay.payment_service.repository.PaymentRepository;
import com.project.razorpay.payment_service.saga.PaymentAuthorizationRecorder;
import com.project.razorpay.payment_service.service.PaymentService;
import com.project.razorpay.payment_service.statemachine.PaymentTransitionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentServiceImpl implements PaymentService {

    private final OrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentGatewayRouter paymentGatewayRouter;
    private final PaymentMapper paymentMapper;
    private final PaymentTransitionService paymentTransitionService;
    private final OutboxEventPublisher eventPublisher;
    private final PaymentAuthorizationRecorder paymentAuthorizationRecorder;

    @Override
    public PaymentResponse initiate(UUID merchantId, PaymentInitRequest request, String idempotencyKey) {

        if (idempotencyKey != null) {
            var existing = paymentAuthorizationRecorder.findExistingAttempt(merchantId, idempotencyKey);
            if (existing.isPresent()) {
                log.info("Idempotency replay for paymentId: {}", existing.get().id());
                return existing.get();
            }
        }

        Payment payment = paymentAuthorizationRecorder.recordPayment(merchantId, request, idempotencyKey);

        PaymentRequest paymentRequest = new PaymentRequest(
                payment.getId(),
                request.orderId(),
                merchantId,
                payment.getAmount(),
                request.method(),
                request.methodDetails()
        );

        PaymentResult result;
        try {
            result = paymentGatewayRouter.initiate(paymentRequest);
        } catch (Exception e) {
            return paymentAuthorizationRecorder.compensateAuthorizationFailure(payment.getId(),
                    "PAYMENT_GATEWAY_ROUTER_UNREACHABLE", e.getMessage());
        }

        return paymentAuthorizationRecorder.applyGatewayResult(payment.getId(), result);
    }

    @Override
    public PaymentStatusResponse getStatus(UUID merchantId, UUID paymentId, UUID orderId) {
        PaymentStatus status = paymentRepository.findStatusByIdAndOrderIdAndMerchantId(paymentId, orderId, merchantId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));
        return new PaymentStatusResponse(paymentId, orderId, status);
    }

    @Override
    @Transactional
    public PaymentResponse capture(UUID merchantId, UUID paymentId) {
        UUID orderId = paymentRepository.findOrderIdByIdAndMerchantId(paymentId, merchantId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));
        OrderRecord order = orderRepository.findByIdAndMerchantIdForUpdate(orderId, merchantId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderId));
        Payment payment = paymentRepository.findByIdAndMerchantIdForUpdate(paymentId, merchantId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));

        if (isAlreadyPaid(order)) {
            throw new BusinessRuleViolationException("ORDER_ALREADY_PAID", "Order already has a captured payment");
        }

        captureAuthorizedPayment(order, payment);
        publishStatusChange(payment);
        return paymentMapper.toResponse(payment);
    }

    private boolean isAlreadyPaid(OrderRecord order) {
        // Earlier manual captures recorded capturedAt without marking the order PAID.
        return order.getOrderStatus() == OrderStatus.PAID
                || paymentRepository.existsByOrder_IdAndCapturedAtIsNotNull(order.getId());
    }

    private void captureAuthorizedPayment(OrderRecord order, Payment payment) {
        paymentTransitionService.apply(payment, PaymentEvent.CAPTURE_REQUEST);

        PaymentResult paymentResult = paymentGatewayRouter.capture(payment.getMethod(), payment.getId());

        if (paymentResult instanceof PaymentResult.Success) {
            paymentTransitionService.apply(payment, PaymentEvent.CAPTURE_SUCCESS);
            payment.setCapturedAt(LocalDateTime.now());
            order.setOrderStatus(OrderStatus.PAID);
            log.info("Payment captured, paymentID: {}", payment.getId());
        } else if (paymentResult instanceof PaymentResult.Failure failure) {
            paymentTransitionService.apply(payment, PaymentEvent.CAPTURE_FAIL);
            payment.setErrorCode(failure.errorCode());
            payment.setErrorDescription(failure.errorDescription());
            log.warn("Payment capture failed, paymentID: {}", payment.getId());
        }
    }

    @Override
    @Transactional
    public PaymentStatus resolveAuthorization(UUID paymentId, UUID sessionId, boolean approved, String bankReference,
                                              String errorCode, String errorDescription) {
        // Match the lock order used by cancellation and refunds.
        UUID orderId = paymentRepository.findOrderIdById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));
        OrderRecord orderRecord = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderId));
        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));

        if (!sessionId.toString().equals(payment.getProcessorReference())) {
            throw new ResourceNotFoundException("Payment", paymentId);
        }

        // Return the saved status if the bank retries a callback we already processed.
        if (payment.getStatus() != PaymentStatus.AUTHORIZING) {
            return payment.getStatus();
        }

        if (approved) {
            payment.setBankReference(bankReference);
            payment.setAuthorizedAt(LocalDateTime.now());

            if (isAlreadyPaid(orderRecord)) {
                // Cancel only the local attempt. The bank approval remains recorded.
                paymentTransitionService.apply(payment, PaymentEvent.CANCEL);
                payment.setErrorCode("ORDER_ALREADY_PAID");
                payment.setErrorDescription("Bank approved the attempt, but capture was skipped because the order was already paid");
            } else {
                paymentTransitionService.apply(payment, PaymentEvent.AUTHORIZE_SUCCESS);
                captureAuthorizedPayment(orderRecord, payment);
            }
        } else {
            paymentTransitionService.apply(payment, PaymentEvent.AUTHORIZE_FAIL);
            payment.setErrorCode(errorCode);
            payment.setErrorDescription(errorDescription);
        }

        publishStatusChange(payment);
        return payment.getStatus();
    }

    private void publishStatusChange(Payment payment) {
        eventPublisher.publish(EventAggregateType.PAYMENT, payment.getId(), "PAYMENT_STATUS_CHANGED",
                Map.of("orderId", payment.getOrder().getId().toString(),
                        "paymentId", payment.getId().toString(),
                        "merchantId", payment.getMerchantId().toString(),
                        "paymentStatus", payment.getStatus().name(),
                        "amountUnits", payment.getAmount().getAmountUnits(),
                        "amountCurrency", payment.getAmount().getCurrency(),
                        "paymentMethod", payment.getMethod()
                )
        );
    }
}
