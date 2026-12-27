package com.alfredontdev.coffeevibes.payments.service;

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;

@ConfigurationProperties(prefix = "app.payments")
public record PaymentProperties(@DurationUnit(ChronoUnit.MINUTES) Duration orderTtl, String frontendUrl) {

    public PaymentProperties {
        if (orderTtl == null || !orderTtl.isPositive()) {
            throw new IllegalStateException("ORDER_PAYMENT_TTL debe ser un tiempo positivo, por ejemplo 60 o 60m");
        }
    }
}
