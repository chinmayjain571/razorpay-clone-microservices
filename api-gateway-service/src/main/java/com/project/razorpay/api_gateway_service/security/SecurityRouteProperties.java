package com.project.razorpay.api_gateway_service.security;

import com.project.razorpay.api_gateway_service.dto.AuthScheme;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Objects;
import java.util.Set;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.security")
public class SecurityRouteProperties {

    private List<String> publicRoutes = List.of();
    private List<AuthRule> authRules = List.of();

    public record AuthRule(String path, List<String> paths, Set<String> methods, Set<AuthScheme> schemes) {
        public AuthRule {
            // Accept the original single-path config as well as grouped paths.
            if (paths == null || paths.isEmpty()) {
                paths = List.of(Objects.requireNonNull(path, "An auth rule requires at least one path"));
            } else if (path != null) {
                throw new IllegalArgumentException("Use either path or paths in an auth rule");
            }
        }
    }
}
