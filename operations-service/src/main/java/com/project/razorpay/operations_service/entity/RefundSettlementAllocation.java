package com.project.razorpay.operations_service.entity;

import com.project.razorpay.common_lib.entity.BaseEntity;
import com.project.razorpay.common_lib.entity.Money;
import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

/** Reservations from failed payouts are released by the settlement-status query. */
@Entity
@Table(name = "refund_settlement_allocation", uniqueConstraints = {
        @UniqueConstraint(name = "uk_refund_settlement_allocation", columnNames = {"refund_id", "settlement_id"})
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RefundSettlementAllocation extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "refund_id", nullable = false)
    private RefundSettlementAdjustment adjustment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "settlement_id", nullable = false)
    private Settlement settlement;

    @Embedded
    private Money amount;
}
