package com.alfredontdev.coffeevibes.catalog;

import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.category;
import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.product;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
@Transactional
class CatalogContractE2ETest {

    record Endpoint(HttpMethod method, String path, String body) {
        @Override public String toString() { return method + " " + path; }
    }

    private static final String NEW_PRODUCT = "{\"name\":\"x\",\"categoryId\":1,\"productType\":\"t\",\"basePrice\":1}";

    /** Endpoints that answer 404 for an admin because the ids/categories do not exist. */
    static Stream<Endpoint> adminNotFoundEndpoints() {
        return Stream.of(
                new Endpoint(HttpMethod.POST, "/products", NEW_PRODUCT),
                new Endpoint(HttpMethod.PUT, "/products/1", "{\"name\":\"x\"}"),
                new Endpoint(HttpMethod.PATCH, "/products/1/stock", "{\"stock\":1}"),
                new Endpoint(HttpMethod.DELETE, "/products/1", null),
                new Endpoint(HttpMethod.PUT, "/categories/1", "{\"name\":\"x\"}"));
    }

    static Stream<Endpoint> writeEndpoints() {
        return Stream.concat(adminNotFoundEndpoints(),
                Stream.of(new Endpoint(HttpMethod.POST, "/categories", "{\"name\":\"x\"}")));
    }

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;

    private MockHttpServletRequestBuilder build(Endpoint e, String role) {
        MockHttpServletRequestBuilder request = request(e.method(), e.path());
        if (role != null) {
            request.header("Authorization", "Bearer " + jwt.generateToken(1, "u@x.com", role));
        }
        if (e.body() != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(e.body());
        }
        return request;
    }

    @ParameterizedTest
    @MethodSource("writeEndpoints")
    void writeEndpointsRejectAnonymousWith401(Endpoint e) throws Exception {
        mvc.perform(build(e, null))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @ParameterizedTest
    @MethodSource("writeEndpoints")
    void writeEndpointsRejectCustomerWith403(Endpoint e) throws Exception {
        mvc.perform(build(e, "CUSTOMER"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("FORBIDDEN"))
            .andExpect(jsonPath("$.error.message").value("No tienes permisos para esta acción"));
    }

    @ParameterizedTest
    @MethodSource("adminNotFoundEndpoints")
    void adminPassesTheSecurityLayerAndGetsTheBusinessAnswer(Endpoint e) throws Exception {
        // Nothing exists in the empty schema, so the answer is 404 — never 401/403.
        mvc.perform(build(e, "ADMIN"))
            .andExpect(status().isNotFound());
    }

    /** Invalid requests (bad body, bad id, malformed JSON) that must be authorized before being validated. */
    static Stream<Endpoint> invalidWriteEndpoints() {
        return Stream.of(
                new Endpoint(HttpMethod.POST, "/products", "{}"),
                new Endpoint(HttpMethod.POST, "/categories", "{}"),
                new Endpoint(HttpMethod.PUT, "/products/abc", "{}"),
                new Endpoint(HttpMethod.PATCH, "/products/1/stock", "{}"),
                new Endpoint(HttpMethod.DELETE, "/products/abc", null),
                new Endpoint(HttpMethod.POST, "/products", "{"));
    }

    @ParameterizedTest
    @MethodSource("invalidWriteEndpoints")
    void customerGets403BeforeRequestValidation(Endpoint e) throws Exception {
        mvc.perform(build(e, "CUSTOMER"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("FORBIDDEN"))
            .andExpect(jsonPath("$.error.message").value("No tienes permisos para esta acción"));
    }

    @Test
    void anonymousGets401BeforeRequestValidation() throws Exception {
        mvc.perform(build(new Endpoint(HttpMethod.POST, "/products", "{}"), null))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
        mvc.perform(build(new Endpoint(HttpMethod.PUT, "/products/abc", "{}"), null))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @Test
    void adminCanCreateACategory() throws Exception {
        mvc.perform(build(new Endpoint(HttpMethod.POST, "/categories", "{\"name\":\"x\"}"), "ADMIN"))
            .andExpect(status().isCreated());
    }

    @Test
    void readEndpointsArePublic() throws Exception {
        mvc.perform(get("/products")).andExpect(status().isOk());
        mvc.perform(get("/categories")).andExpect(status().isOk());
        mvc.perform(get("/products/999999")).andExpect(status().isNotFound());
    }

    @Test
    void productJsonHasExactlyTheExpressKeysAndFormats() throws Exception {
        Category cafe = categories.save(category("Café", "cafe"));
        Product p = products.save(product(cafe, "Latte", "bebida", "4.5"));

        mvc.perform(get("/products/" + p.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data", hasKey("id")))
            .andExpect(jsonPath("$.data", hasKey("name")))
            .andExpect(jsonPath("$.data", hasKey("description")))
            .andExpect(jsonPath("$.data", hasKey("imageUrl")))
            .andExpect(jsonPath("$.data", hasKey("categoryId")))
            .andExpect(jsonPath("$.data", hasKey("productType")))
            .andExpect(jsonPath("$.data", hasKey("hasSizes")))
            .andExpect(jsonPath("$.data", hasKey("basePrice")))
            .andExpect(jsonPath("$.data", hasKey("stock")))
            .andExpect(jsonPath("$.data", hasKey("isActive")))
            .andExpect(jsonPath("$.data", hasKey("createdAt")))
            .andExpect(jsonPath("$.data", hasKey("updatedAt")))
            .andExpect(jsonPath("$.data", hasKey("category")))
            .andExpect(jsonPath("$.data", hasKey("sizes")))
            .andExpect(jsonPath("$.data", hasKey("modifiers")))
            .andExpect(jsonPath("$.data", not(hasKey("active"))))
            .andExpect(jsonPath("$.data.description").value(nullValue()))
            .andExpect(jsonPath("$.data.imageUrl").value(nullValue()))
            .andExpect(jsonPath("$.data.basePrice").value("4.50"))
            .andExpect(jsonPath("$.data.createdAt")
                    .value(matchesPattern("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z")))
            .andExpect(jsonPath("$.data.updatedAt")
                    .value(matchesPattern("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z")));
    }

    @Test
    void openApiDocumentListsTheCatalogPaths() throws Exception {
        mvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("\"/products\"")))
            .andExpect(content().string(containsString("\"/products/{id}/stock\"")))
            .andExpect(content().string(containsString("\"/categories\"")));
    }
}
