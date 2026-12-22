package com.alfredontdev.coffeevibes.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class AppPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Cfg.class);

    @EnableConfigurationProperties(AppProperties.class)
    static class Cfg {}

    @Test
    void bindsJwtAndSplitsCorsOrigins() {
        runner.withPropertyValues(
                "app.jwt.secret=0123456789012345678901234567890123456789",
                "app.jwt.expires-in=24h",
                "app.cors-origins=http://a.com, http://b.com")
            .run(ctx -> {
                AppProperties p = ctx.getBean(AppProperties.class);
                assertThat(p.jwt().expiresIn()).isEqualTo(Duration.ofHours(24));
                assertThat(p.jwt().secret()).hasSize(40);
                assertThat(p.corsOrigins()).isEqualTo(List.of("http://a.com", "http://b.com"));
            });
    }
}
