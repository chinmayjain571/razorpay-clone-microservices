package com.project.razorpay.api_gateway_service.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class GatewayAuthenticationException extends RuntimeException {
    private final HttpStatus status;
    private final String errorCode;

    public GatewayAuthenticationException(String message) {
        this(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", message);
    }

    public GatewayAuthenticationException(HttpStatus status, String errorCode, String message) {
        super(message);
        this.status = status;
        this.errorCode = errorCode;
    }
}
