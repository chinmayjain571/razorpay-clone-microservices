package com.project.razorpay.payment_service.statemachine;

import com.project.razorpay.common_lib.enums.RefundEvent;
import com.project.razorpay.common_lib.enums.RefundStatus;
import com.project.razorpay.common_lib.exception.InvalidStateTransitionException;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class RefundStateMachine {
    private record Transition(RefundStatus from, RefundEvent event) { }

    private static final Map<Transition, RefundStatus> TRANSITIONS = Map.ofEntries(
            Map.entry(new Transition(RefundStatus.PENDING, RefundEvent.CREATE), RefundStatus.PENDING),
            Map.entry(new Transition(RefundStatus.PENDING, RefundEvent.SUBMIT), RefundStatus.PROCESSING),
            // Confirmation may arrive before the bank's acceptance response is persisted.
            Map.entry(new Transition(RefundStatus.PENDING, RefundEvent.COMPLETE), RefundStatus.PROCESSED),
            Map.entry(new Transition(RefundStatus.PENDING, RefundEvent.FAIL), RefundStatus.FAILED),
            Map.entry(new Transition(RefundStatus.PROCESSING, RefundEvent.COMPLETE), RefundStatus.PROCESSED),
            Map.entry(new Transition(RefundStatus.PROCESSING, RefundEvent.FAIL), RefundStatus.FAILED)
    );

    public RefundStatus transition(RefundStatus current, RefundEvent event) {
        RefundStatus next = TRANSITIONS.get(new Transition(current, event));
        if (next == null) {
            throw new InvalidStateTransitionException(String.valueOf(current), event.name());
        }
        return next;
    }
}
