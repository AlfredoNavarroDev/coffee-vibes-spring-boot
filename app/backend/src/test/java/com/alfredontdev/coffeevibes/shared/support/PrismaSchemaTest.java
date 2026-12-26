package com.alfredontdev.coffeevibes.shared.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class PrismaSchemaTest {

    @Autowired JdbcTemplate jdbc;

    @Test
    void catalogTablesFromPrismaExist() {
        Integer tables = jdbc.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema = 'public'
                  and table_name in ('Category', 'Product', 'ProductSize', 'ProductModifier')
                """, Integer.class);
        assertThat(tables).isEqualTo(4);
    }

    @Test
    void sizeEnumHasThreeValues() {
        Integer labels = jdbc.queryForObject("""
                select count(*) from pg_enum e join pg_type t on t.oid = e.enumtypid
                where t.typname = 'Size'
                """, Integer.class);
        assertThat(labels).isEqualTo(3);
    }

    @Test
    void lastMigrationLeavesRoleWithCustomerAndAdminOnly() {
        String roles = jdbc.queryForObject("""
                select string_agg(e.enumlabel, ',' order by e.enumsortorder)
                from pg_enum e join pg_type t on t.oid = e.enumtypid
                where t.typname = 'Role'
                """, String.class);
        assertThat(roles).isEqualTo("CUSTOMER,ADMIN");
    }
}
