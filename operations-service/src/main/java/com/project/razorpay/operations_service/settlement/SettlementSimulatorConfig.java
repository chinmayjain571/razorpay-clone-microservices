package com.project.razorpay.operations_service.settlement;

import com.project.razorpay.common_lib.enums.ChaosMode;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "settlement.simulator")
@Getter
@Setter
public class SettlementSimulatorConfig {

    private int pollIntervalMs = 5000;
    private ChaosMode chaosMode = ChaosMode.NORMAL;
    private int minDelaySeconds = 2;
    private int maxDelaySeconds = 8;
    private int successRate = 90;
}
