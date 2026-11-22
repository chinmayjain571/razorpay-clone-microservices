package com.project.razorpay.api_gateway_service.dto;

import com.project.razorpay.api_gateway_service.security.SecurityRouteProperties;
import org.springframework.http.server.PathContainer;

import java.util.Set;

public record RouteAccess(
        PathContainer path,
        boolean publicRoute,
        Set<AuthScheme> schemes
) {
}
