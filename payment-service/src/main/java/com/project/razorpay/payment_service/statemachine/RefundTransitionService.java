package com.project.razorpay.payment_service.statemachine;

import com.project.razorpay.common_lib.enums.RefundActor;
import com.project.razorpay.common_lib.enums.RefundEvent;
import com.project.razorpay.common_lib.enums.RefundStatus;
import com.project.razorpay.payment_service.entity.Refund;
import com.project.razorpay.payment_service.entity.RefundTransitionLog;
import com.project.razorpay.payment_service.repository.RefundTransitionLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class RefundTransitionService {
    private final RefundStateMachine stateMachine;
    private final RefundTransitionLogRepository transitionLogRepository;

    public RefundStatus apply(Refund refund, RefundEvent event, RefundActor actor) {
        RefundStatus previous = refund.getStatus();
        RefundStatus next = stateMachine.transition(previous, event);
        refund.setStatus(next);
        transitionLogRepository.save(RefundTransitionLog.builder()
                .refund(refund).fromStatus(previous).event(event).toStatus(next)
                .actor(actor).occurredAt(LocalDateTime.now()).build());
        return next;
    }
}
