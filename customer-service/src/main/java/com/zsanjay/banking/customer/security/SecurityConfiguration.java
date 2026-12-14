package com.zsanjay.banking.customer.security;

import com.zsanjay.banking.customer.api.CustomerApi;
import com.zsanjay.banking.customer.api.HealthApi;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;

/** Every endpoint needs a rule here: anything not listed is denied. */
@Configuration
public class SecurityConfiguration {

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http, @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors) {
        // The standard handlers set WWW-Authenticate, then GlobalExceptionHandler writes the documented body.
        BearerTokenAuthenticationEntryPoint challenge = new BearerTokenAuthenticationEntryPoint();
        AuthenticationEntryPoint unauthorized = (request, response, e) -> {
            challenge.commence(request, response, e);
            errors.resolveException(request, response, null, e);
        };
        BearerTokenAccessDeniedHandler insufficientScope = new BearerTokenAccessDeniedHandler();
        AccessDeniedHandler forbidden = (request, response, e) -> {
            insufficientScope.handle(request, response, e);
            errors.resolveException(request, response, null, e);
        };
        return http
                .authorizeHttpRequests(requests -> requests
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, HealthApi.PATH_GET_HEALTH).permitAll()
                        .requestMatchers(HttpMethod.POST, CustomerApi.PATH_CREATE_CUSTOMER)
                        .hasAuthority("SCOPE_customers:write")
                        .requestMatchers(HttpMethod.PATCH, CustomerApi.PATH_UPDATE_CUSTOMER,
                                CustomerApi.PATH_CHANGE_KYC_STATUS)
                        .hasAuthority("SCOPE_customers:write")
                        .requestMatchers(HttpMethod.GET, CustomerApi.PATH_GET_CUSTOMER,
                                CustomerApi.PATH_CUSTOMER_EXISTS_BY_EXTERNAL_ID,
                                CustomerApi.PATH_CUSTOMER_EXISTS_BY_EMAIL)
                        .hasAuthority("SCOPE_customers:read")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(server -> server
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden))
                .addFilterBefore(new SecurityErrorFilter(errors), BearerTokenAuthenticationFilter.class)
                // Safe without CSRF protection: callers send a token explicitly, and there are no cookies or sessions.
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
    }
}
