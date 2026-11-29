package com.project.razorpay.api_gateway_service.security;

import com.project.razorpay.api_gateway_service.auth_handler.ApiKeyAuthHandler;
import com.project.razorpay.api_gateway_service.auth_handler.BankCallbackAuthHandler;
import com.project.razorpay.api_gateway_service.auth_handler.CheckoutCodeAuthHandler;
import com.project.razorpay.api_gateway_service.auth_handler.JwtAuthHandler;
import com.project.razorpay.api_gateway_service.dto.AuthScheme;
import com.project.razorpay.api_gateway_service.exception.GatewayAuthenticationException;
import com.project.razorpay.common_lib.exception.RateLimitException;
import com.project.razorpay.common_lib.web.MerchantContextFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@RequiredArgsConstructor
public class GatewayAuthFilter extends OncePerRequestFilter {

    private static final Set<AuthScheme> CHECKOUT_ONLY = Set.of(AuthScheme.CHECKOUT);
    private static final String PUBLIC_ROUTE = GatewayAuthFilter.class.getName() + ".publicRoute";

    private final JwtAuthHandler jwtAuthHandler;
    private final ApiKeyAuthHandler apiKeyAuthHandler;
    private final CheckoutCodeAuthHandler checkoutCodeAuthHandler;
    private final BankCallbackAuthHandler bankCallbackAuthHandler;
    private final SecurityRouteMatcher securityRouteMatcher;
    private final ObjectMapper objectMapper;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        log.info("Incoming request: {}", request.getRequestURI());

        var access = securityRouteMatcher.accessFor(request);
        if (access.publicRoute()) {
            // Pass the public-route decision to Spring Security without matching the path again.
            request.setAttribute(PUBLIC_ROUTE, true);
            filterChain.doFilter(request, response);
            return;
        }

        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        AuthScheme scheme = authScheme(authHeader);  // scheme -> CHECKOUT, BASIC(API_KEY), BEARER(JWT), BANK_CALLBACK

        // Return 401 if the auth scheme is missing or unknown.
        if (scheme == null) {
            authenticationRequired(response, access.schemes().equals(CHECKOUT_ONLY));
            return;
        }
        // Return 403 if this endpoint does not allow the supplied scheme.
        if (!access.schemes().contains(scheme)) {
            forbidden(response);
            return;
        }

        var wrapped = new HeaderAugmentingRequestWrapper(request);
        try {
            var identityHeaders = switch (scheme) {
                case CHECKOUT -> checkoutCodeAuthHandler.authenticate(wrapped, response, access.path(), authHeader);
                case BASIC -> apiKeyAuthHandler.authenticate(authHeader, response);
                case BEARER -> jwtAuthHandler.authenticate(authHeader.substring(AuthScheme.BEARER.prefix().length()));
                case BANK_CALLBACK -> bankCallbackAuthHandler.authenticate(wrapped, authHeader);
            };
            identityHeaders.forEach(wrapped::putHeader);
        } catch (RateLimitException e) {
            response.setHeader("Retry-After", String.valueOf(e.getRetryAfterSeconds()));
            reject(response, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMIT_EXCEEDED", e.getMessage());
            return;
        } catch (GatewayAuthenticationException e) {
            if (scheme == AuthScheme.CHECKOUT && e.getStatus() == HttpStatus.UNAUTHORIZED) {
                response.setHeader(HttpHeaders.WWW_AUTHENTICATE, AuthScheme.CHECKOUT.name());
            }
            reject(response, e.getStatus(), e.getErrorCode(), e.getMessage());
            return;
        } catch (Exception e) {
            log.warn("Gateway auth failed for path={}", request.getRequestURI(), e);
            reject(response, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Invalid credentials");
            return;
        }

        setRequestAuthentication(scheme, wrapped);

        if (scheme == AuthScheme.CHECKOUT) {
            try {
                checkoutCodeAuthHandler.forwardCheckoutRequest(wrapped, response, filterChain, authHeader);
            } catch (GatewayAuthenticationException e) {
                reject(response, e.getStatus(), e.getErrorCode(), e.getMessage());
            }
            return;
        }
        filterChain.doFilter(wrapped, response);
    }

    private static void setRequestAuthentication(AuthScheme scheme, HttpServletRequest request) {
        // Use the bank identity for callbacks and the verified merchant ID for merchant requests.
        String principal = scheme == AuthScheme.BANK_CALLBACK
                ? "mock-bank"
                : request.getHeader(MerchantContextFilter.MERCHANT_ID_HEADER);
        var authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of());
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }

    private static AuthScheme authScheme(String authorization) {
        return switch (authorization) {
            case null -> null;
            case String auth when auth.startsWith(AuthScheme.CHECKOUT.prefix()) -> AuthScheme.CHECKOUT;
            case String auth when auth.startsWith(AuthScheme.BASIC.prefix()) -> AuthScheme.BASIC;
            case String auth when auth.startsWith(AuthScheme.BEARER.prefix()) -> AuthScheme.BEARER;
            case String auth when auth.startsWith(AuthScheme.BANK_CALLBACK.prefix()) -> AuthScheme.BANK_CALLBACK;
            default -> null;
        };
    }

    static boolean isPublicRequest(HttpServletRequest request) {
        return Boolean.TRUE.equals(request.getAttribute(PUBLIC_ROUTE));
    }

    void authenticationRequired(HttpServletResponse response, boolean checkoutOnly) throws IOException {
        if (checkoutOnly) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, AuthScheme.CHECKOUT.name());
        }
        reject(response, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Missing or invalid Authorization header");
    }

    void forbidden(HttpServletResponse response) throws IOException {
        reject(response, HttpStatus.FORBIDDEN, "AUTH_SCHEME_NOT_ALLOWED",
                "This authentication scheme is not allowed for the endpoint");
    }

    private void reject(
            HttpServletResponse response,
            HttpStatus status,
            String errorCode,
            String message
    ) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), Map.of("errorCode", errorCode, "errorDescription", message));
    }
}
