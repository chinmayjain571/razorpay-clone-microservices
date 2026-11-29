package com.project.razorpay.api_gateway_service.security;

import com.project.razorpay.api_gateway_service.auth_handler.ApiKeyAuthHandler;
import com.project.razorpay.api_gateway_service.auth_handler.BankCallbackAuthHandler;
import com.project.razorpay.api_gateway_service.auth_handler.CheckoutCodeAuthHandler;
import com.project.razorpay.api_gateway_service.auth_handler.JwtAuthHandler;
import com.project.razorpay.common_lib.idempotency.IdempotencyFilter;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class WebSecurityConfig {

    // Prevent Spring Boot from auto-registering this filter in the gateway.
    // Downstream services handle duplicate requests.
    @Bean
    FilterRegistrationBean<IdempotencyFilter> idempotencyFilterRegistration(IdempotencyFilter filter) {
        var registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    SecurityFilterChain gatewaySecurity(
            HttpSecurity http, JwtAuthHandler jwt, ApiKeyAuthHandler apiKey, CheckoutCodeAuthHandler checkout,
            BankCallbackAuthHandler bankCallback, SecurityRouteMatcher routes, ObjectMapper mapper
    ) {
        // Register this filter only inside Spring Security's chain.
        var gatewayAuth = new GatewayAuthFilter(jwt, apiKey, checkout, bankCallback, routes, mapper);
        return http
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Gateway credentials are sent in headers, and no login session is created.
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                // Keep the cache policy set by each endpoint.
                .headers(headers -> headers.cacheControl(cache -> cache.disable()))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, ex) -> gatewayAuth.authenticationRequired(response, false))
                        .accessDeniedHandler((request, response, ex) -> gatewayAuth.forbidden(response)))
                .addFilterBefore(gatewayAuth, AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(access -> access
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(GatewayAuthFilter::isPublicRequest).permitAll()
                        .anyRequest().authenticated())
                .build();
    }
}
