package com.alfredontdev.coffeevibes.shared.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** One failing statement per test: PostgreSQL aborts the transaction after the first violation. */
@SpringBootTest
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
@Transactional
class SchemaTest {

    @Autowired JdbcTemplate jdbc;

    int user;
    int otherUser;
    int address;
    int category;
    int product;

    @BeforeEach
    void seed() {
        user = id("""
                insert into "User" ("email") values ('schema@x.com') returning "id"
                """);
        otherUser = id("""
                insert into "User" ("email") values ('other-schema@x.com') returning "id"
                """);
        address = id("""
                insert into "Address" ("userId", "street", "city", "isDefault")
                values (%d, 'Calle 1', 'Lima', true) returning "id"
                """.formatted(user));
        category = id("""
                insert into "Category" ("name", "slug") values ('Schema', 'schema') returning "id"
                """);
        product = id("""
                insert into "Product" ("name", "categoryId", "productType", "basePrice")
                values ('P', %d, 'grano', 1) returning "id"
                """.formatted(category));
    }

    private int id(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    private void rejected(String sql) {
        assertThatThrownBy(() -> jdbc.update(sql)).isInstanceOf(DataIntegrityViolationException.class);
    }

    private String fill(String sql) {
        return sql.replace("{user}", "" + user).replace("{other}", "" + otherUser)
                .replace("{address}", "" + address).replace("{category}", "" + category)
                .replace("{product}", "" + product);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "insert into \"User\" (\"email\") values ('SCHEMA@x.com')",
        "insert into \"User\" (\"email\") values ('   ')",
        "insert into \"Address\" (\"userId\", \"street\", \"city\", \"isDefault\") values ({user}, 's', 'c', true)",
        "insert into \"Address\" (\"userId\", \"street\", \"city\") values ({user}, '', 'c')",
        "insert into \"Address\" (\"userId\", \"street\", \"city\") values ({user}, 's', ' ')",
        "insert into \"Category\" (\"name\", \"slug\") values ('X', '')",
        "insert into \"Product\" (\"name\", \"categoryId\", \"productType\", \"basePrice\") values ('N', {category}, 'otro', 1)",
        "update \"Product\" set \"stock\" = -1 where \"id\" = {product}",
        "update \"Product\" set \"basePrice\" = -1 where \"id\" = {product}",
        "update \"Product\" set \"name\" = ' ' where \"id\" = {product}",
        "insert into \"ProductSize\" (\"productId\", \"size\", \"price\") values ({product}, 'SMALL', -1)",
        "insert into \"ProductModifier\" (\"productId\", \"name\", \"extraPrice\") values ({product}, 'm', -1)",
        "insert into \"Order\" (\"userId\", \"deliveryType\", \"subtotal\", \"deliveryFee\", \"total\") values ({user}, 'LOCAL', 1, 0, 2)",
        "insert into \"Order\" (\"userId\", \"deliveryType\", \"subtotal\", \"deliveryFee\", \"total\") values ({user}, 'LOCAL', -1, 0, -1)",
        "insert into \"Order\" (\"userId\", \"deliveryType\", \"subtotal\", \"total\") values ({user}, 'DELIVERY', 1, 1)",
        "insert into \"Order\" (\"userId\", \"addressId\", \"deliveryType\", \"subtotal\", \"total\") values ({user}, {address}, 'LOCAL', 1, 1)",
        "insert into \"Order\" (\"userId\", \"addressId\", \"deliveryType\", \"deliveryStreet\", \"deliveryCity\", \"subtotal\", \"total\") values ({other}, {address}, 'DELIVERY', 's', 'c', 1, 1)"
    })
    void rejectsInvalidRows(String sql) {
        rejected(fill(sql));
    }

    /** The constraint name is asserted so a row cannot pass by breaking some other rule. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        OrderItem_unitPrice_check            | insert into "OrderItem" ("orderId", "productId", "productName", "quantity", "unitPrice", "totalPrice") values ({order}, {product}, 'P', 1, -1, 0)
        OrderItem_totalPrice_check           | insert into "OrderItem" ("orderId", "productId", "productName", "quantity", "unitPrice", "totalPrice") values ({order}, {product}, 'P', 1, 1, -1)
        OrderItem_productName_check          | insert into "OrderItem" ("orderId", "productId", "productName", "quantity", "unitPrice", "totalPrice") values ({order}, {product}, ' ', 1, 1, 1)
        OrderItemModifier_modifierName_check | insert into "OrderItemModifier" ("orderItemId", "modifierId", "modifierName", "extraPrice") values ({item}, {modifier}, ' ', 0)
        OrderItemModifier_extraPrice_check   | insert into "OrderItemModifier" ("orderItemId", "modifierId", "modifierName", "extraPrice") values ({item}, {modifier}, 'm', -1)
        Payment_amount_check                 | insert into "Payment" ("orderId", "amount") values ({order}, -1)
        Order_deliveryFee_check              | insert into "Order" ("userId", "deliveryType", "subtotal", "deliveryFee", "total") values ({user}, 'LOCAL', 2, -1, 1)
        Category_name_check                  | insert into "Category" ("name", "slug") values (' ', 'blank-name')
        Category_name_key                    | insert into "Category" ("name", "slug") values ('Schema', 'another')
        Category_slug_key                    | insert into "Category" ("name", "slug") values ('Another', 'schema')
        ProductSize_productId_size_key       | insert into "ProductSize" ("productId", "size", "price") values ({product}, 'LARGE', 2)
        User_googleId_key                    | insert into "User" ("email", "googleId") values ('second-google@x.com', 'google-1')
        """)
    void rejectsWithTheIntendedConstraint(String constraint, String sql) {
        int order = localOrder();
        int item = id("""
                insert into "OrderItem" ("orderId", "productId", "productName", "quantity", "unitPrice", "totalPrice")
                values (%d, %d, 'P', 1, 1, 1) returning "id"
                """.formatted(order, product));
        int modifier = id("""
                insert into "ProductModifier" ("productId", "name") values (%d, 'seeded') returning "id"
                """.formatted(product));
        jdbc.update("insert into \"ProductSize\" (\"productId\", \"size\", \"price\") values (" + product + ", 'LARGE', 1)");
        jdbc.update("update \"User\" set \"googleId\" = 'google-1' where \"id\" = " + user);
        String filled = fill(sql).replace("{order}", "" + order).replace("{item}", "" + item)
                .replace("{modifier}", "" + modifier);

        assertThatThrownBy(() -> jdbc.update(filled))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("\"" + constraint + "\"");
    }

    @Test
    void rejectsZeroQuantity() {
        int order = localOrder();

        rejected("""
                insert into "OrderItem" ("orderId", "productId", "productName", "quantity", "unitPrice", "totalPrice")
                values (%d, %d, 'P', 0, 1, 0)
                """.formatted(order, product));
    }

    @Test
    void rejectsAProductSizeWithoutTheSizeCopy() {
        int size = id("""
                insert into "ProductSize" ("productId", "size", "price") values (%d, 'SMALL', 1) returning "id"
                """.formatted(product));

        rejected("""
                insert into "OrderItem"
                    ("orderId", "productId", "productSizeId", "productName", "quantity", "unitPrice", "totalPrice")
                values (%d, %d, %d, 'P', 1, 1, 1)
                """.formatted(localOrder(), product, size));
    }

    @Test
    void rejectsARepeatedModifierNamePerProduct() {
        String sql = "insert into \"ProductModifier\" (\"productId\", \"name\") values (" + product + ", 'm')";
        jdbc.update(sql);

        rejected(sql);
    }

    @Test
    void allowsSeveralPaymentsPerOrderButNotARepeatedMercadoPagoId() {
        int order = localOrder();
        String sql = "insert into \"Payment\" (\"orderId\", \"mpPaymentId\", \"amount\") values (" + order + ", '%s', 1)";
        jdbc.update(sql.formatted("mp-1"));
        jdbc.update(sql.formatted("mp-2"));

        rejected(sql.formatted("mp-1"));
    }

    @Test
    void deletingAnAddressKeepsTheCopyOnTheOrder() {
        int order = id("""
                insert into "Order" ("userId", "addressId", "deliveryType", "deliveryStreet", "deliveryCity",
                                     "subtotal", "total")
                values (%d, %d, 'DELIVERY', 'Calle 1', 'Lima', 1, 1) returning "id"
                """.formatted(user, address));

        jdbc.update("delete from \"Address\" where \"id\" = " + address);

        Map<String, Object> row = jdbc.queryForMap("select * from \"Order\" where \"id\" = " + order);
        assertThat(row.get("addressId")).isNull();
        assertThat(row.get("userId")).isEqualTo(user);
        assertThat(row.get("deliveryStreet")).isEqualTo("Calle 1");
    }

    @Test
    void referenceDataAndEnumsAreInPlace() {
        assertThat(jdbc.queryForList("select \"code\" from \"ProductType\" order by \"code\"", String.class))
                .containsExactly("accesorio", "bebida", "grano", "molido");
        assertThat(jdbc.queryForObject("""
                select string_agg(e.enumlabel, ',' order by e.enumsortorder)
                from pg_enum e join pg_type t on t.oid = e.enumtypid where t.typname = 'OrderStatus'
                """, String.class)).isEqualTo("PENDING,PAID,PREPARING,READY,DELIVERED,CANCELLED");
    }

    @Test
    void noTimestampColumnLacksTimeZone() {
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_schema = 'public' and data_type = 'timestamp without time zone'
                  and table_name <> 'flyway_schema_history'
                """, Integer.class)).isZero();
    }

    private int localOrder() {
        return id("""
                insert into "Order" ("userId", "deliveryType", "subtotal", "total")
                values (%d, 'LOCAL', 1, 1) returning "id"
                """.formatted(user));
    }
}
