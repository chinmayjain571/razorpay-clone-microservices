package com.project.razorpay.operations_service.settlement.refund;

import com.project.razorpay.common_lib.entity.Money;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class RefundSettlementKafkaConsumer {

    private final RefundSettlementAdjustmentService adjustmentService;

    @KafkaListener(
            topics = "${app.kafka.topics.refund:refund.events}",
            groupId = "${app.kafka.refund-accounting-group:operations-refund-accounting}"
    )
    public void onRefundEvent(ConsumerRecord<String, Map<String, Object>> record, Acknowledgment ack) {
        Map<String, Object> envelope = record.value();
        if ("REFUND_PROCESSED".equals(envelope.get("eventType"))) {
            if (!(envelope.get("data") instanceof Map<?, ?> data)) {
                throw new IllegalArgumentException("Refund event data is missing");
            }
            adjustmentService.record(
                    UUID.fromString(required(data, "refundId")),
                    UUID.fromString(required(data, "paymentId")),
                    UUID.fromString(required(data, "merchantId")),
                    Money.of(Integer.parseInt(required(data, "amountUnits")), required(data, "amountCurrency")));
        }
        // The service transaction has committed before the offset is acknowledged.
        ack.acknowledge();
    }

    private String required(Map<?, ?> data, String name) {
        Object value = data.get(name);
        if (value == null) {
            throw new IllegalArgumentException("Refund event field is missing: " + name);
        }
        return value.toString();
    }
}
