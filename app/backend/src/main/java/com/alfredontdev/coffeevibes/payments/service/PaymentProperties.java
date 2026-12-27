package com.alfredontdev.coffeevibes.payments.service;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.payments")
public record PaymentProperties(Duration orderTtl, String frontendUrl) {}
