package com.project.razorpay.operations_service.settlement.state;

import com.project.razorpay.common_lib.enums.SettlementActor;
import com.project.razorpay.common_lib.enums.SettlementEvent;
import com.project.razorpay.common_lib.enums.SettlementStatus;
import com.project.razorpay.operations_service.entity.Settlement;
import com.project.razorpay.operations_service.entity.SettlementTransitionLog;
import com.project.razorpay.operations_service.repository.SettlementTransitionLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class SettlementTransitionService {

    private final SettlementStateMachine settlementStateMachine;
    private final SettlementTransitionLogRepository settlementTransitionLogRepository;

    public SettlementStatus apply(
            Settlement settlement,
            SettlementEvent event,
            SettlementActor actor
    ) {
        SettlementStatus current = settlement.getStatus();
        SettlementStatus next = settlementStateMachine.transition(current, event);

        SettlementTransitionLog transitionLog = SettlementTransitionLog.builder()
                .settlement(settlement)
                .fromStatus(current)
                .event(event)
                .toStatus(next)
                .actor(actor)
                .occurredAt(LocalDateTime.now())
                .build();

        settlement.setStatus(next);
        settlementTransitionLogRepository.save(transitionLog);
        return next;
    }
}
