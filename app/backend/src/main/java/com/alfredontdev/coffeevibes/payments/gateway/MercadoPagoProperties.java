package com.alfredontdev.coffeevibes.payments.gateway;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.mp")
public record MercadoPagoProperties(String accessToken, String webhookSecret, boolean sandbox) {

    /** The generated one would print the secrets if this object ever reached a log. */
    @Override
    public String toString() {
        return "MercadoPagoProperties[accessToken=***, webhookSecret=***, sandbox=" + sandbox + "]";
    }
}
