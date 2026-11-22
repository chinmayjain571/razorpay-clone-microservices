package com.project.razorpay.api_gateway_service.dto;

import org.springframework.web.util.pattern.PathPattern;

import java.util.Set;

public record RouteRule(
        PathPattern path,
        Set<String> methods,
        Set<AuthScheme> schemes
) {
}
