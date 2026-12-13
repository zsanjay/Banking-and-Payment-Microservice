package com.zsanjay.banking.customer;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.Set;

@Validated
@ConfigurationProperties("customer")
public record CustomerProperties(@NotEmpty Set<String> supportedNationalities, @NotNull @Valid RateLimit rateLimit) {

    public record RateLimit(@Positive int requests, @NotNull Duration window) {
    }
}
