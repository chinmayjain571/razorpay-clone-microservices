package com.project.razorpay.operations_service.entity;

import com.project.razorpay.common_lib.entity.BaseEntity;
import com.project.razorpay.common_lib.entity.Money;
import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

/** A refund debit is recovered only if its original payment was paid to the merchant. */
@Entity
@Table(name = "refund_settlement_adjustment", indexes = {
        @Index(name = "idx_refund_adjustment_merchant", columnList = "merchant_id")
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RefundSettlementAdjustment extends BaseEntity {

    @Id
    @Column(name = "refund_id")
    private UUID refundId;

    @Column(name = "payment_id", nullable = false)
    private UUID paymentId;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Embedded
    private Money amount;
}
