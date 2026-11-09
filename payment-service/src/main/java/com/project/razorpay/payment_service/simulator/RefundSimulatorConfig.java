package com.project.razorpay.payment_service.simulator;

import com.project.razorpay.common_lib.enums.ChaosMode;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;

@Configuration
@ConfigurationProperties(prefix = "refund.simulator")
@Validated
@Getter
@Setter
public class RefundSimulatorConfig {

    private boolean enabled = true;

    @Min(100)
    private int pollIntervalMs = 2000;

    @Min(1)
    @Max(1000)
    private int batchSize = 100;

    @NotNull
    private ChaosMode chaosMode = ChaosMode.NORMAL;

    @Min(0)
    @Max(86400)
    private int minDelaySeconds = 1;

    @Min(0)
    @Max(86400)
    private int maxDelaySeconds = 5;

    @Min(0)
    @Max(100)
    private int successRate = 100;

    @AssertTrue(message = "refund.simulator.max-delay-seconds must be at least min-delay-seconds")
    public boolean isDelayRangeValid() {
        return maxDelaySeconds >= minDelaySeconds;
    }
}
