package com.alfredontdev.coffeevibes.shared.security;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Requests per minute and client address. */
@ConfigurationProperties(prefix = "app.rate-limit")
@Validated
public record RateLimitProperties(@Positive int login, @Positive int google, @Positive int register) {}
