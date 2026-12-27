package com.alfredontdev.coffeevibes.payments;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.catalog.CatalogFixtures;
import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.payments.gateway.CreatedPreference;
import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.gateway.PaymentGateway;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Not @Transactional: each request must commit on its own, as in production. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class PaymentE2ETest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean PaymentGateway gateway;

    private User owner;
    private User stranger;
    private Category category;
    private Product muffin;

    @BeforeEach
    void setUp() {
        owner = users.save(new User("pay-owner@x.com", "Owner", "h"));
        stranger = users.save(new User("pay-stranger@x.com", "S", "h"));
        category = categories.save(CatalogFixtures.category("Pay E2E", "pay-e2e"));
        muffin = CatalogFixtures.product(category, "Muffin", "bebida", "4.50");
        muffin.setStock(10);
        muffin = products.save(muffin);
    }

    @AfterEach
    void cleanUp() {
        Object[] ids = {owner.getId(), stranger.getId()};
        String mine = "select \"id\" from \"Order\" where \"userId\" in (?, ?)";
        jdbc.update("delete from \"Payment\" where \"orderId\" in (" + mine + ")", ids);
        jdbc.update("delete from \"OrderItem\" where \"orderId\" in (" + mine + ")", ids);
        jdbc.update("delete from \"Order\" where \"userId\" in (?, ?)", ids);
        jdbc.update("delete from \"Product\" where \"id\" = ?", muffin.getId());
        jdbc.update("delete from \"Category\" where \"id\" = ?", category.getId());
        jdbc.update("delete from \"User\" where \"id\" in (?, ?)", ids);
    }

    private MockHttpServletRequestBuilder as(User user, MockHttpServletRequestBuilder request) {
        return request.header("Authorization",
                "Bearer " + jwt.generateToken(user.getId(), user.getEmail(), "CUSTOMER"));
    }

    private MockHttpServletRequestBuilder preference(User user, String body) {
        return as(user, post("/payments/create-preference").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private int newOrder() throws Exception {
        String body = "{\"deliveryType\":\"LOCAL\",\"items\":[{\"productId\":" + muffin.getId() + ",\"quantity\":2}]}";
        String json = mvc.perform(as(owner, post("/orders").contentType(MediaType.APPLICATION_JSON).content(body)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.data.id");
    }

    private int orderWithPreference() throws Exception {
        int id = newOrder();
        when(gateway.createPreference(any()))
                .thenReturn(new CreatedPreference("pref-1", "https://mp/init", "https://mp/sandbox"));
        mvc.perform(preference(owner, "{\"orderId\":" + id + "}")).andExpect(status().isOk());
        return id;
    }

    private String orderStatus(int id) {
        return jdbc.queryForObject("select \"status\"::text from \"Order\" where \"id\" = ?", String.class, id);
    }

    @Test
    void createPreferenceReturnsTheCheckoutUrls() throws Exception {
        int id = newOrder();
        when(gateway.createPreference(any()))
                .thenReturn(new CreatedPreference("pref-1", "https://mp/init", "https://mp/sandbox"));

        mvc.perform(preference(owner, "{\"orderId\":" + id + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Preferencia de pago creada"))
                .andExpect(jsonPath("$.data.preferenceId").value("pref-1"))
                .andExpect(jsonPath("$.data.initPoint").value("https://mp/sandbox")) // dev profile
                .andExpect(jsonPath("$.data.sandboxInitPoint").value("https://mp/sandbox"));

        mvc.perform(as(owner, get("/payments/" + id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderId").value(id))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.mpPreferenceId").value("pref-1"))
                .andExpect(jsonPath("$.data.amount").value("9.00"));
    }

    @Test
    void createPreferenceChecksInputAndOwner() throws Exception {
        int id = newOrder();

        for (String body : new String[] {"{}", "{\"orderId\":\"abc\"}", "{\"orderId\":1.5}"}) {
            mvc.perform(preference(owner, body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.error.details[0].message").value("ID de pedido requerido"));
        }
        mvc.perform(preference(owner, "{\"orderId\":999999}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.message").value("Pedido no encontrado"));
        mvc.perform(preference(stranger, "{\"orderId\":" + id + "}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.message").value("No tienes permiso para pagar este pedido"));
        mvc.perform(post("/payments/create-preference").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void readingAPaymentChecksIdOwnerAndExistence() throws Exception {
        int id = newOrder();

        mvc.perform(as(owner, get("/payments/" + id)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.message").value("Pago no encontrado"));
        mvc.perform(as(stranger, get("/payments/" + id)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.message").value("No tienes permiso para ver este pago"));
        mvc.perform(as(owner, get("/payments/abc")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details[0].message").value("ID de pedido invalido"));
    }

    @Test
    void verifyPaysTheOrderOnceHoweverOftenItRuns() throws Exception {
        int id = orderWithPreference();
        when(gateway.searchPayments(id))
                .thenReturn(List.of(new GatewayPayment("e2e-1", id, "approved", new BigDecimal("9.00"), "PEN", Instant.now())));

        mvc.perform(as(owner, post("/payments/verify/" + id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.orderStatus").value("approved"));
        mvc.perform(as(owner, post("/payments/verify/" + id)))
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.alreadyProcessed").value(true));

        org.assertj.core.api.Assertions.assertThat(orderStatus(id)).isEqualTo("PAID");
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "select count(*) from \"Payment\" where \"orderId\" = ?", Integer.class, id)).isEqualTo(1);
    }

    @Test
    void aRejectionKeepsTheOrderPendingAndTheStockReserved() throws Exception {
        int id = orderWithPreference();
        when(gateway.searchPayments(id))
                .thenReturn(List.of(new GatewayPayment("e2e-2", id, "rejected", new BigDecimal("9.00"), "PEN", Instant.now())));

        for (int i = 0; i < 2; i++) {
            mvc.perform(as(owner, post("/payments/verify/" + id)))
                    .andExpect(jsonPath("$.data.status").value("REJECTED"));
        }

        org.assertj.core.api.Assertions.assertThat(orderStatus(id)).isEqualTo("PENDING");
        org.assertj.core.api.Assertions.assertThat(products.findById(muffin.getId()).orElseThrow().getStock())
                .isEqualTo(8);
    }

    @Test
    void verifyIgnoresAChargeOlderThanTheOrder() throws Exception {
        int id = orderWithPreference();
        when(gateway.searchPayments(id)).thenReturn(List.of(new GatewayPayment("e2e-old", id, "approved",
                new BigDecimal("9.00"), "PEN", Instant.now().minus(java.time.Duration.ofDays(30)))));

        mvc.perform(as(owner, post("/payments/verify/" + id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.message").value("No se encontraron pagos en Mercado Pago"));

        org.assertj.core.api.Assertions.assertThat(orderStatus(id)).isEqualTo("PENDING");
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject("select count(*) from \"Payment\" "
                + "where \"orderId\" = ? and \"mpPaymentId\" is not null", Integer.class, id)).isZero();
    }
}
