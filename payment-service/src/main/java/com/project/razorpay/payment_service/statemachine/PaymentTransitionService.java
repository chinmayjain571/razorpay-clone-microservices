package com.project.razorpay.payment_service.statemachine;

import com.project.razorpay.common_lib.enums.PaymentActor;
import com.project.razorpay.common_lib.enums.PaymentEvent;
import com.project.razorpay.common_lib.enums.PaymentStatus;
import com.project.razorpay.payment_service.entity.Payment;
import com.project.razorpay.payment_service.entity.PaymentTransitionLog;
import com.project.razorpay.payment_service.repository.PaymentTransitionLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class PaymentTransitionService {

    private final PaymentTransitionLogRepository paymentTransitionLogRepository;
    private final PaymentStateMachine paymentStateMachine;

    public PaymentStatus apply(Payment payment, PaymentEvent event) {

        PaymentStatus current = payment.getStatus();
        PaymentStatus next = paymentStateMachine.transition(current, event);

        PaymentTransitionLog log = PaymentTransitionLog.builder()
                .payment(payment)
                .fromStatus(current)
                .event(event)
                .toStatus(next)
                .actor(PaymentActor.SYSTEM) //TODO: fetch merchant context to identify actor
                .occurredAt(LocalDateTime.now())
                .build();

        payment.setStatus(next);
        paymentTransitionLogRepository.save(log);

        return next;
    }
}
