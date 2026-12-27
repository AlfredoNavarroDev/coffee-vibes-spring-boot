package com.alfredontdev.coffeevibes.payments.gateway;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.mp")
public record MercadoPagoProperties(String accessToken, String webhookSecret, boolean sandbox) {}
