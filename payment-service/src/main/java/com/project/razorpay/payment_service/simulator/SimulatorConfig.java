package com.project.razorpay.payment_service.simulator;

import com.project.razorpay.common_lib.enums.ChaosMode;
import com.project.razorpay.common_lib.enums.PaymentMethod;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;

import java.util.HashMap;
import java.util.Map;

@Configuration
@ConfigurationProperties(prefix = "payment.simulator")
@Validated
@Getter
@Setter
public class SimulatorConfig {

    private Integer pollIntervalMs = 2000;

    @Min(1)
    @Max(1000)
    private int batchSize = 100;

    private ChaosMode chaosMode = ChaosMode.NORMAL;
    private Map<String, MethodSimulatorConfig> methods = new HashMap<>();

    public MethodSimulatorConfig configFor(PaymentMethod method) {
        return methods.getOrDefault(method.name(), new MethodSimulatorConfig());
    }

    @Getter
    @Setter
    public static  class MethodSimulatorConfig{
        private Integer minDelaySeconds = 1;
        private Integer maxDelaySeconds = 5;
        private Integer successRate = 80;
    }
}
