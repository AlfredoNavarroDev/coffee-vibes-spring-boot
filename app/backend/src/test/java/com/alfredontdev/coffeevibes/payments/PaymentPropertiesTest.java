package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.payments.service.PaymentProperties;
import java.time.Duration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class PaymentPropertiesTest {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(PaymentProperties.class)
    static class Config {}

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class)
            .withPropertyValues("app.payments.frontend-url=http://front");

    @ParameterizedTest
    @CsvSource({"60,PT60M", "90m,PT1H30M", "2h,PT2H"})
    void readsTheTtlWithMinutesAsTheDefaultUnit(String value, Duration expected) {
        runner.withPropertyValues("app.payments.order-ttl=" + value).run(context ->
                assertThat(context.getBean(PaymentProperties.class).orderTtl()).isEqualTo(expected));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "0", "-5", "-1m"})
    void refusesToStartWithoutAPositiveTtl(String value) {
        runner.withPropertyValues("app.payments.order-ttl=" + value).run(context -> assertThat(context)
                .getFailure().rootCause().hasMessageContaining("ORDER_PAYMENT_TTL"));
    }

    @org.junit.jupiter.api.Test
    void refusesToStartWhenTheTtlIsMissing() {
        runner.run(context -> assertThat(context).getFailure().rootCause().hasMessageContaining("ORDER_PAYMENT_TTL"));
    }
}
