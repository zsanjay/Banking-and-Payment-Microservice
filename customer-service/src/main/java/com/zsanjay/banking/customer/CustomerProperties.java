package com.zsanjay.banking.customer;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.time.Duration;

@Validated
@ConfigurationProperties("customer")
public record CustomerProperties(
        @NotNull @Valid RateLimit rateLimit,
        @NotNull @Valid KycNotification kycNotification) {

    public record RateLimit(@Positive int requests, @NotNull Duration window) {
    }

    public record KycNotification(
            @NotNull URI url, @NotNull Duration connectTimeout, @NotNull Duration readTimeout) {
    }
}
