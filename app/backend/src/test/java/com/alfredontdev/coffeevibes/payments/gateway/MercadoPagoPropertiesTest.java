package com.alfredontdev.coffeevibes.payments.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MercadoPagoPropertiesTest {

    @Test
    void toStringHidesTheSecrets() {
        assertThat(new MercadoPagoProperties("the-token", "the-secret", true).toString())
                .doesNotContain("the-token", "the-secret")
                .contains("sandbox=true");
    }
}
