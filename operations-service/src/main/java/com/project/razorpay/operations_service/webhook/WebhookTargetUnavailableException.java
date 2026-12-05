package com.project.razorpay.operations_service.webhook;

public class WebhookTargetUnavailableException extends RuntimeException {

    WebhookTargetUnavailableException(Throwable cause) {
        super("Merchant webhook target lookup is temporarily unavailable", cause);
    }
}
