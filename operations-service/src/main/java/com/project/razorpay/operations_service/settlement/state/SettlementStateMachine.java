package com.project.razorpay.operations_service.settlement.state;

import com.project.razorpay.common_lib.enums.SettlementEvent;
import com.project.razorpay.common_lib.enums.SettlementStatus;
import com.project.razorpay.common_lib.exception.InvalidStateTransitionException;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class SettlementStateMachine {

    private record Transition(SettlementStatus from, SettlementEvent event) {
    }

    private static final Map<Transition, SettlementStatus> TRANSITIONS = Map.ofEntries(
            Map.entry(new Transition(SettlementStatus.CREATED, SettlementEvent.INITIATE),
                    SettlementStatus.INITIATED),
            Map.entry(new Transition(SettlementStatus.INITIATED, SettlementEvent.ACCEPT),
                    SettlementStatus.PENDING),
            Map.entry(new Transition(SettlementStatus.CREATED, SettlementEvent.FAIL),
                    SettlementStatus.FAILED),
            Map.entry(new Transition(SettlementStatus.INITIATED, SettlementEvent.FAIL),
                    SettlementStatus.FAILED),
            Map.entry(new Transition(SettlementStatus.PENDING, SettlementEvent.COMPLETE),
                    SettlementStatus.PROCESSED),
            Map.entry(new Transition(SettlementStatus.PENDING, SettlementEvent.FAIL),
                    SettlementStatus.FAILED)
    );

    public SettlementStatus transition(SettlementStatus current, SettlementEvent event) {
        SettlementStatus next = TRANSITIONS.get(new Transition(current, event));
        if (next == null) {
            throw new InvalidStateTransitionException(current.name(), event.name());
        }
        return next;
    }
}
