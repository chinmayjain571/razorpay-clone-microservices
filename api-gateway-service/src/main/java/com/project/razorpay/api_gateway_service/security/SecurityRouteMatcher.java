package com.project.razorpay.api_gateway_service.security;

import com.project.razorpay.api_gateway_service.dto.RouteAccess;
import com.project.razorpay.api_gateway_service.dto.RouteRule;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.server.RequestPath;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.util.Comparator;
import java.util.List;
import java.util.Set;

@Component
public class SecurityRouteMatcher {

    private static final PathPatternParser PARSER = PathPatternParser.defaultInstance;

    private final SecurityRouteProperties properties;
    private final List<RouteRule> authRules;
    private final AntPathMatcher antPathMatcher = new AntPathMatcher();

    public SecurityRouteMatcher(SecurityRouteProperties properties) {
        this.properties = properties;
        this.authRules = properties.getAuthRules().stream()
                .flatMap(rule -> {
                    var methods = Set.copyOf(rule.methods());
                    var schemes = Set.copyOf(rule.schemes());
                    return rule.paths().stream().map(path -> new RouteRule(PARSER.parse(path), methods, schemes));
                })
                .sorted(Comparator.comparing(RouteRule::path, PathPattern.SPECIFICITY_COMPARATOR))
                .toList();
    }

    RouteAccess accessFor(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String method = request.getMethod();
        var path = RequestPath.parse(uri, request.getContextPath()).pathWithinApplication();
        var rule = authRules.stream()
                .filter(candidate -> candidate.methods().contains(method) && candidate.path().matches(path))
                .findFirst();
        boolean publicRoute = rule.isEmpty() && isPublic(uri);
        // Non-public routes with no matching rule have no allowed auth schemes.
        return new RouteAccess(path, publicRoute, rule.map(RouteRule::schemes).orElse(Set.of()));
    }

    private boolean isPublic(String path) {
        return properties.getPublicRoutes().stream().anyMatch(pattern -> antPathMatcher.match(pattern, path));
    }
}
