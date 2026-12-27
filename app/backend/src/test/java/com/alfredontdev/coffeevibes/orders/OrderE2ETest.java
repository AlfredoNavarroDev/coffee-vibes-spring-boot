package com.alfredontdev.coffeevibes.orders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.addresses.entity.Address;
import com.alfredontdev.coffeevibes.addresses.repository.AddressRepository;
import com.alfredontdev.coffeevibes.catalog.CatalogFixtures;
import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import java.util.Collections;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Not @Transactional: each request must commit on its own, as in production. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class OrderE2ETest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;
    @Autowired AddressRepository addresses;
    @Autowired JdbcTemplate jdbc;

    private User owner;
    private User stranger;
    private Category category;
    private Product latte;
    private Product muffin;
    private int sizeId;
    private int modifierId;
    private int addressId;
    private int strangerAddressId;

    @BeforeEach
    void setUp() {
        owner = users.save(new User("order-owner@x.com", "Owner", "h"));
        stranger = users.save(new User("order-stranger@x.com", "S", "h"));
        category = categories.save(CatalogFixtures.category("Orders E2E", "orders-e2e"));
        latte = CatalogFixtures.product(category, "Latte", "bebida", "4.00");
        latte.setHasSizes(true);
        latte.setStock(10);
        latte = products.save(latte);
        muffin = CatalogFixtures.product(category, "Muffin", "bebida", "4.50");
        muffin.setStock(1);
        muffin = products.save(muffin);
        sizeId = jdbc.queryForObject("insert into \"ProductSize\" (\"productId\", \"size\", \"price\") "
                + "values (?, 'LARGE', 6.00) returning \"id\"", Integer.class, latte.getId());
        modifierId = jdbc.queryForObject("insert into \"ProductModifier\" (\"productId\", \"name\", \"extraPrice\") "
                + "values (?, 'Avena', 1.50) returning \"id\"", Integer.class, latte.getId());
        addressId = addresses.save(new Address(owner.getId(), "Av. Uno", "Lima", "Azul", false)).getId();
        strangerAddressId = addresses.save(new Address(stranger.getId(), "Otra", "Lima", null, false)).getId();
    }

    @AfterEach
    void cleanUp() {
        Object[] ids = {owner.getId(), stranger.getId()};
        String mine = "select \"id\" from \"Order\" where \"userId\" in (?, ?)";
        jdbc.update("delete from \"OrderItemModifier\" where \"orderItemId\" in "
                + "(select \"id\" from \"OrderItem\" where \"orderId\" in (" + mine + "))", ids);
        jdbc.update("delete from \"OrderItem\" where \"orderId\" in (" + mine + ")", ids);
        jdbc.update("delete from \"Payment\" where \"orderId\" in (" + mine + ")", ids);
        jdbc.update("delete from \"Order\" where \"userId\" in (?, ?)", ids);
        jdbc.update("delete from \"Address\" where \"userId\" in (?, ?)", ids);
        for (Product p : new Product[] {latte, muffin}) {
            jdbc.update("delete from \"ProductSize\" where \"productId\" = ?", p.getId());
            jdbc.update("delete from \"ProductModifier\" where \"productId\" = ?", p.getId());
            jdbc.update("delete from \"Product\" where \"id\" = ?", p.getId());
        }
        jdbc.update("delete from \"Category\" where \"id\" = ?", category.getId());
        jdbc.update("delete from \"User\" where \"id\" in (?, ?)", ids);
    }

    private MockHttpServletRequestBuilder as(User user, String role, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + jwt.generateToken(user.getId(), user.getEmail(), role));
    }

    private MockHttpServletRequestBuilder as(User user, MockHttpServletRequestBuilder request) {
        return as(user, "CUSTOMER", request);
    }

    private ResultActions send(String body) throws Exception {
        return mvc.perform(as(owner, post("/orders").contentType(MediaType.APPLICATION_JSON).content(body)));
    }

    private String latteLine(int quantity) {
        return "{\"productId\":" + latte.getId() + ",\"productSizeId\":" + sizeId + ",\"quantity\":" + quantity
                + ",\"modifiers\":[{\"modifierId\":" + modifierId + "}]}";
    }

    private String muffinLine(int quantity) {
        return "{\"productId\":" + muffin.getId() + ",\"quantity\":" + quantity + "}";
    }

    private String delivery(int address, String... lines) {
        return "{\"deliveryType\":\"DELIVERY\",\"addressId\":" + address + ",\"items\":["
                + String.join(",", lines) + "]}";
    }

    private static String local(String... lines) {
        return "{\"deliveryType\":\"LOCAL\",\"items\":[" + String.join(",", lines) + "]}";
    }

    private int create(String body) throws Exception {
        String json = send(body).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.data.id");
    }

    private int stockOf(Product p) {
        return jdbc.queryForObject("select \"stock\" from \"Product\" where \"id\" = ?", Integer.class, p.getId());
    }

    @Test
    void createReturns201WithTheExpressShape() throws Exception {
        int id = JsonPath.read(send(delivery(addressId, latteLine(2), muffinLine(1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message").value("Pedido creado exitosamente"))
                .andExpect(jsonPath("$.data.userId").value(owner.getId()))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.deliveryType").value("DELIVERY"))
                .andExpect(jsonPath("$.data.addressId").value(addressId))
                .andExpect(jsonPath("$.data.subtotal").value("19.50"))
                .andExpect(jsonPath("$.data.deliveryFee").value("5.00"))
                .andExpect(jsonPath("$.data.total").value("24.50"))
                .andExpect(jsonPath("$.data.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.data.payment").value(nullValue()))
                .andExpect(jsonPath("$.data", org.hamcrest.Matchers.hasKey("payment")))
                .andExpect(jsonPath("$.data.user").doesNotExist())
                .andExpect(jsonPath("$.data", not(org.hamcrest.Matchers.hasKey("address"))))
                .andExpect(jsonPath("$.data.deliveryStreet").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].productId").value(latte.getId()))
                .andExpect(jsonPath("$.data.items[0].productSizeId").value(sizeId))
                .andExpect(jsonPath("$.data.items[0].quantity").value(2))
                .andExpect(jsonPath("$.data.items[0].unitPrice").value("6.00"))
                .andExpect(jsonPath("$.data.items[0].totalPrice").value("15.00"))
                .andExpect(jsonPath("$.data.items[0].product.name").value("Latte"))
                .andExpect(jsonPath("$.data.items[0].product.stock").value(8))
                .andExpect(jsonPath("$.data.items[0].product.category").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].productSize.id").value(sizeId))
                .andExpect(jsonPath("$.data.items[0].productSize.size").value("LARGE"))
                .andExpect(jsonPath("$.data.items[0].productSize.price").value("6.00"))
                .andExpect(jsonPath("$.data.items[0].modifiers[0].extraPrice").value("1.50"))
                .andExpect(jsonPath("$.data.items[0].modifiers[0].modifier.name").value("Avena"))
                .andExpect(jsonPath("$.data.items[1].productSize").value(nullValue()))
                .andReturn().getResponse().getContentAsString(), "$.data.id");

        assertThat(stockOf(latte)).isEqualTo(8);
        assertThat(jdbc.queryForMap("select \"deliveryStreet\", \"deliveryCity\", \"deliveryReference\" "
                + "from \"Order\" where \"id\" = ?", id))
                .containsEntry("deliveryStreet", "Av. Uno")
                .containsEntry("deliveryCity", "Lima")
                .containsEntry("deliveryReference", "Azul");
        assertThat(jdbc.queryForMap("select \"productSizeId\", \"size\"::text as \"size\" from \"OrderItem\" "
                + "where \"orderId\" = ? and \"productId\" = ?", id, latte.getId()))
                .containsEntry("productSizeId", sizeId)
                .containsEntry("size", "LARGE");
    }

    @Test
    void localIgnoresTheAddressAndBlankNotesBecomeNull() throws Exception {
        send("{\"deliveryType\":\"LOCAL\",\"addressId\":" + strangerAddressId + ",\"notes\":\"  \",\"items\":["
                + muffinLine(1) + "]}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.addressId").value(nullValue()))
                .andExpect(jsonPath("$.data.deliveryFee").value("0.00"))
                .andExpect(jsonPath("$.data.total").value("4.50"))
                .andExpect(jsonPath("$.data.notes").value(nullValue()));
    }

    @Test
    void invalidBodiesAre400() throws Exception {
        send("{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.error.details[?(@.field == 'deliveryType')].message")
                        .value("Tipo de entrega invalido"))
                .andExpect(jsonPath("$.error.details[?(@.field == 'items')].message")
                        .value("Debe incluir al menos un producto"));
        send("{\"deliveryType\":\"DRONE\",\"items\":[" + muffinLine(1) + "]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.error.details[0].message").value("Tipo de entrega invalido"));
        send(local())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details[0].message").value("Debe incluir al menos un producto"));
        send(local(muffinLine(0)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details[0].message").value("Cantidad debe ser mayor a 0"));
        send(local("null"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details[0].message").value("Producto invalido"));
    }

    private void assertRejected(String body, String code, String message) throws Exception {
        ResultActions result = send(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value(code));
        if (message != null) {
            result.andExpect(jsonPath("$.error.details[0].message").value(message));
        }
        assertThat(jdbc.queryForObject("select count(*) from \"Order\" where \"userId\" = ?",
                Integer.class, owner.getId())).isZero();
    }

    private static String[] repeat(String line, int times) {
        return Collections.nCopies(times, line).toArray(String[]::new);
    }

    @Test
    void decimalsInIntegerFieldsAre400() throws Exception {
        assertRejected(local("{\"productId\":" + muffin.getId() + ",\"quantity\":1.5}"), "BAD_REQUEST", null);
        assertRejected(local("{\"productId\":1.5,\"quantity\":1}"), "BAD_REQUEST", null);
    }

    @Test
    void oversizedOrdersAre400() throws Exception {
        assertRejected(local(repeat(muffinLine(1), 21)),
                "VALIDATION_ERROR", "Máximo 20 productos por pedido");
        String modifiers = String.join(",", repeat("{\"modifierId\":" + modifierId + "}", 21));
        assertRejected(local("{\"productId\":" + latte.getId() + ",\"productSizeId\":" + sizeId
                        + ",\"quantity\":1,\"modifiers\":[" + modifiers + "]}"),
                "VALIDATION_ERROR", "Máximo 20 modificadores por producto");
        assertRejected(local(muffinLine(101)), "VALIDATION_ERROR", "Cantidad máxima 100");
    }

    @Test
    void twentyLinesAreAccepted() throws Exception {
        jdbc.update("update \"Product\" set \"stock\" = 20 where \"id\" = ?", muffin.getId());

        send(local(repeat(muffinLine(1), 20))).andExpect(status().isCreated());

        assertThat(stockOf(muffin)).isZero();
    }

    @Test
    void someoneElsesAddressIs403AndKeepsStock() throws Exception {
        send(delivery(strangerAddressId, muffinLine(1)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.message").value("No tienes permiso para usar esta direccion"));

        assertThat(stockOf(muffin)).isEqualTo(1);
    }

    @Test
    void insufficientStockRollsBackEveryLine() throws Exception {
        send(local(latteLine(2), muffinLine(2)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.error.message").value("Stock insuficiente para Muffin. Disponible: 1"))
                .andExpect(jsonPath("$.error.details").doesNotExist());

        assertThat(stockOf(latte)).isEqualTo(10);
        assertThat(stockOf(muffin)).isEqualTo(1);
    }

    @Test
    void detailShowsTheCopiesAfterEditsAndDeletes() throws Exception {
        int id = create(delivery(addressId, latteLine(1)));
        jdbc.update("update \"Address\" set \"street\" = 'Nueva' where \"id\" = ?", addressId);
        jdbc.update("update \"Product\" set \"name\" = 'Renombrado' where \"id\" = ?", latte.getId());
        jdbc.update("update \"ProductModifier\" set \"name\" = 'Soja' where \"id\" = ?", modifierId);
        jdbc.update("delete from \"Address\" where \"id\" = ?", addressId);
        jdbc.update("delete from \"ProductSize\" where \"id\" = ?", sizeId);

        mvc.perform(as(owner, get("/orders/" + id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.name").value("Owner"))
                .andExpect(jsonPath("$.data.user.email").value(owner.getEmail()))
                .andExpect(jsonPath("$.data.addressId").value(nullValue()))
                .andExpect(jsonPath("$.data.address.id").value(nullValue()))
                .andExpect(jsonPath("$.data.address.userId").value(owner.getId()))
                .andExpect(jsonPath("$.data.address.street").value("Av. Uno"))
                .andExpect(jsonPath("$.data.address.reference").value("Azul"))
                .andExpect(jsonPath("$.data.address.isDefault").value(false))
                .andExpect(jsonPath("$.data.items[0].product.name").value("Latte"))
                .andExpect(jsonPath("$.data.items[0].productSizeId").value(nullValue()))
                .andExpect(jsonPath("$.data.items[0].productSize.id").value(nullValue()))
                .andExpect(jsonPath("$.data.items[0].productSize.size").value("LARGE"))
                .andExpect(jsonPath("$.data.items[0].modifiers[0].modifier.name").value("Avena"))
                .andExpect(jsonPath("$.data.payment").value(nullValue()));
    }

    @Test
    void aLocalOrderHasANullAddress() throws Exception {
        int id = create(local(muffinLine(1)));

        mvc.perform(as(owner, get("/orders/" + id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", org.hamcrest.Matchers.hasKey("address")))
                .andExpect(jsonPath("$.data.address").value(nullValue()));
    }

    @Test
    void listIsOwnOnlyNewestFirstUnlessAdmin() throws Exception {
        int first = create(local(latteLine(1)));
        int second = create(local(latteLine(1)));

        mvc.perform(as(owner, get("/orders")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", contains(second, first)))
                .andExpect(jsonPath("$.data[0].user.email").value(owner.getEmail()))
                .andExpect(jsonPath("$.data[0].items[0].product.name").value("Latte"));
        mvc.perform(as(stranger, get("/orders")))
                .andExpect(jsonPath("$.data[*].id", not(hasItem(first))))
                .andExpect(jsonPath("$.data[*].id", not(hasItem(second))));
        mvc.perform(as(stranger, "ADMIN", get("/orders")))
                .andExpect(jsonPath("$.data[*].id", hasItem(first)))
                .andExpect(jsonPath("$.data[*].id", hasItem(second)));
        mvc.perform(as(stranger, "ADMIN", get("/orders/" + first))).andExpect(status().isOk());
    }

    @Test
    void getRejectsStrangersUnknownAndBadIds() throws Exception {
        int id = create(local(muffinLine(1)));

        mvc.perform(as(stranger, get("/orders/" + id)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.error.message").value("No tienes permiso para ver este pedido"));
        mvc.perform(as(owner, get("/orders/2147483647")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.message").value("Pedido no encontrado"));
        mvc.perform(as(owner, get("/orders/abc")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details[0].field").value("id"))
                .andExpect(jsonPath("$.error.details[0].message").value("ID invalido"));
        mvc.perform(get("/orders")).andExpect(status().isUnauthorized());
    }

    private ResultActions changeStatus(String role, int id, String body) throws Exception {
        return mvc.perform(as(stranger, role,
                patch("/orders/" + id + "/status").contentType(MediaType.APPLICATION_JSON).content(body)));
    }

    @Test
    void adminChangesTheStatusAndGetsTheFlatShape() throws Exception {
        int id = create(local(muffinLine(1)));

        changeStatus("ADMIN", id, "{\"status\":\"PAID\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Estado del pedido actualizado"))
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.status").value("PAID"))
                .andExpect(jsonPath("$.data.total").value("4.50"))
                .andExpect(jsonPath("$.data.updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.data", not(org.hamcrest.Matchers.hasKey("items"))))
                .andExpect(jsonPath("$.data", not(org.hamcrest.Matchers.hasKey("payment"))))
                .andExpect(jsonPath("$.data", not(org.hamcrest.Matchers.hasKey("user"))))
                .andExpect(jsonPath("$.data", not(org.hamcrest.Matchers.hasKey("address"))));
        assertThat(stockOf(muffin)).isZero();
    }

    @Test
    void cancellingRestoresTheStock() throws Exception {
        int id = create(local(latteLine(2), latteLine(1), muffinLine(1)));

        changeStatus("ADMIN", id, "{\"status\":\"CANCELLED\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));

        assertThat(stockOf(latte)).isEqualTo(10);
        assertThat(stockOf(muffin)).isEqualTo(1);
    }

    @Test
    void anAdminCancelsAPaidOrderAndTheStockComesBack() throws Exception {
        int id = create(local(muffinLine(1)));
        changeStatus("ADMIN", id, "{\"status\":\"PAID\"}").andExpect(status().isOk());

        changeStatus("ADMIN", id, "{\"status\":\"CANCELLED\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));

        assertThat(stockOf(muffin)).isEqualTo(1);
    }

    @Test
    void statusChangesAreRejectedForCustomersBadValuesAndUnknownIds() throws Exception {
        int id = create(local(muffinLine(1)));

        changeStatus("CUSTOMER", id, "{}").andExpect(status().isForbidden());
        for (String body : new String[] {"{}", "{\"status\":\"LOST\"}"}) {
            changeStatus("ADMIN", id, body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.details[0].field").value("status"))
                    .andExpect(jsonPath("$.error.details[0].message").value("Estado invalido"));
        }
        changeStatus("ADMIN", 2147483647, "{\"status\":\"PAID\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.message").value("Pedido no encontrado"));
    }

    @Test
    void ordersCarryTheirPayment() throws Exception {
        int id = create(local(muffinLine(1)));
        jdbc.update("insert into \"Payment\" (\"orderId\", \"mpPaymentId\", \"status\", \"amount\") "
                + "values (?, 'mp-ord-1', 'APPROVED', 4.50)", id);

        mvc.perform(as(owner, get("/orders/" + id)))
                .andExpect(jsonPath("$.data.payment.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.payment.amount").value("4.50"))
                .andExpect(jsonPath("$.data.payment.mpPaymentId").value("mp-ord-1"));
        mvc.perform(as(owner, get("/orders")))
                .andExpect(jsonPath("$.data[0].payment.status").value("APPROVED"));
    }
}
