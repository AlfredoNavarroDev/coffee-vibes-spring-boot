package com.alfredontdev.coffeevibes.shared.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = "spring.flyway.locations=classpath:db/migration,classpath:db/seed")
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class SeedCatalogTest {

    @Autowired JdbcTemplate jdbc;

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from \"" + table + "\"", Integer.class);
    }

    @Test
    void loadsTheSampleCatalogAndNoAccounts() {
        assertThat(count("Category")).isEqualTo(5);
        assertThat(count("Product")).isEqualTo(10);
        assertThat(count("ProductSize")).isEqualTo(9);
        assertThat(count("ProductModifier")).isEqualTo(12);
        assertThat(count("User")).isZero();
    }

    @Test
    void sizePricesStartAtTheBasePrice() {
        assertThat(jdbc.queryForObject("""
                select string_agg(s."price"::text, ',' order by s."size")
                from "ProductSize" s join "Product" p on p."id" = s."productId" where p."name" = 'Espresso'
                """, String.class)).isEqualTo("8.00,10.00,12.00");
    }

    @Test
    void sampleImagesDoNotUseTheRemovedPhotos() {
        assertThat(jdbc.queryForObject("""
                select count(*) from "Product"
                where "imageUrl" like '%photo-1514432324607%' or "imageUrl" like '%photo-1525803377221%'
                """, Integer.class)).isZero();
    }
}
