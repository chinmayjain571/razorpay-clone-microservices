package com.project.razorpay.api_gateway_service.dto;

public enum AuthScheme {
    BEARER("Bearer "),
    BASIC("Basic "),
    CHECKOUT("Checkout "),
    BANK_CALLBACK("BankCallback ");

    private final String prefix;

    AuthScheme(String prefix) {
        this.prefix = prefix;
    }

    public String prefix() {
        return prefix;
    }
}
