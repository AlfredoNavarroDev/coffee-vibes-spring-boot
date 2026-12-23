package com.alfredontdev.coffeevibes.catalog;

import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.category;
import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.product;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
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
class ProductWriteE2ETest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;

    Category cafe;

    @BeforeEach
    void setUp() {
        cafe = categories.save(category("Café", "cafe"));
    }

    private MockHttpServletRequestBuilder asAdmin(MockHttpServletRequestBuilder request, String body) {
        return request.header("Authorization", "Bearer " + jwt.generateToken(1, "admin@x.com", "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private String createBody(String name, Object categoryId, String basePrice) {
        return """
                {"name":"%s","categoryId":%s,"productType":"bebida","basePrice":%s}
                """.formatted(name, categoryId, basePrice);
    }

    @Test
    void createReturns201WithDefaultsAndRelations() throws Exception {
        mvc.perform(asAdmin(post("/products"), createBody("Latte", cafe.getId(), "\"4.5\"")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.message").value("Producto creado"))
            .andExpect(jsonPath("$.data.name").value("Latte"))
            .andExpect(jsonPath("$.data.basePrice").value("4.50"))
            .andExpect(jsonPath("$.data.hasSizes").value(false))
            .andExpect(jsonPath("$.data.stock").value(0))
            .andExpect(jsonPath("$.data.isActive").value(true))
            .andExpect(jsonPath("$.data.category.slug").value("cafe"))
            .andExpect(jsonPath("$.data.sizes").isEmpty())
            .andExpect(jsonPath("$.data.modifiers").isEmpty());
    }

    @Test
    void createAcceptsNumericPrice() throws Exception {
        mvc.perform(asAdmin(post("/products"), createBody("Latte", cafe.getId(), "4.5")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.basePrice").value("4.50"));
    }

    @Test
    void createWithMissingFieldsIs400ListingEveryField() throws Exception {
        mvc.perform(asAdmin(post("/products"), "{}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.error.message").value("Datos inválidos"))
            .andExpect(jsonPath("$.error.details[?(@.field=='name')].message").value("Nombre requerido"))
            .andExpect(jsonPath("$.error.details[?(@.field=='categoryId')].message").value("Categoría requerida"))
            .andExpect(jsonPath("$.error.details[?(@.field=='productType')].message").value("Tipo de producto requerido"))
            .andExpect(jsonPath("$.error.details[?(@.field=='basePrice')].message").value("Precio base requerido"));
    }

    @Test
    void createWithNegativeStockIs400() throws Exception {
        String body = """
                {"name":"X","categoryId":%d,"productType":"grano","basePrice":1,"stock":-1}
                """.formatted(cafe.getId());

        mvc.perform(asAdmin(post("/products"), body))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.details[0].field").value("stock"))
            .andExpect(jsonPath("$.error.details[0].message").value("Stock debe ser entero >= 0"));
    }

    @Test
    void createWithUnknownCategoryIs404() throws Exception {
        mvc.perform(asAdmin(post("/products"), createBody("Latte", 999999, "4.5")))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.message").value("Categoría no encontrada"));
    }

    @Test
    void createIgnoresClientSuppliedIsActive() throws Exception {
        String body = """
                {"name":"X","categoryId":%d,"productType":"grano","basePrice":1,"isActive":false}
                """.formatted(cafe.getId());

        mvc.perform(asAdmin(post("/products"), body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.isActive").value(true));
    }

    @Test
    void updateChangesProvidedFieldsOnly() throws Exception {
        Product p = products.save(product(cafe, "Latte", "bebida", "4.50"));

        mvc.perform(asAdmin(put("/products/" + p.getId()), "{\"name\":\"Latte grande\",\"basePrice\":5}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.message").value("Producto actualizado"))
            .andExpect(jsonPath("$.data.name").value("Latte grande"))
            .andExpect(jsonPath("$.data.basePrice").value("5.00"))
            .andExpect(jsonPath("$.data.productType").value("bebida"))
            .andExpect(jsonPath("$.data.category.slug").value("cafe"));
    }

    @Test
    void updateWithBlankNameIs400() throws Exception {
        Product p = products.save(product(cafe, "Latte", "bebida", "4.50"));

        mvc.perform(asAdmin(put("/products/" + p.getId()), "{\"name\":\" \"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.details[0].field").value("name"))
            .andExpect(jsonPath("$.error.details[0].message").value("Nombre no puede estar vacío"));
    }

    @Test
    void updateUnknownProductIs404() throws Exception {
        mvc.perform(asAdmin(put("/products/999999"), "{\"name\":\"X\"}"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.message").value("Producto no encontrado"));
    }

    @Test
    void patchStockReturnsFlatProduct() throws Exception {
        Product p = products.save(product(cafe, "Latte", "bebida", "4.50"));

        mvc.perform(asAdmin(patch("/products/" + p.getId() + "/stock"), "{\"stock\":25}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.message").value("Stock actualizado"))
            .andExpect(jsonPath("$.data.stock").value(25))
            .andExpect(jsonPath("$.data.category").doesNotExist())
            .andExpect(jsonPath("$.data.sizes").doesNotExist())
            .andExpect(jsonPath("$.data.modifiers").doesNotExist());
    }

    @Test
    void patchStockWithNegativeOrMissingValueIs400() throws Exception {
        Product p = products.save(product(cafe, "Latte", "bebida", "4.50"));

        mvc.perform(asAdmin(patch("/products/" + p.getId() + "/stock"), "{\"stock\":-3}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.details[0].message").value("Stock debe ser entero >= 0"));
        mvc.perform(asAdmin(patch("/products/" + p.getId() + "/stock"), "{}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.details[0].message").value("Stock debe ser entero >= 0"));
    }

    @Test
    void patchStockOfUnknownProductIs404() throws Exception {
        mvc.perform(asAdmin(patch("/products/999999/stock"), "{\"stock\":1}"))
            .andExpect(status().isNotFound());
    }

    @Test
    void deleteSoftDeletesAndHidesTheProduct() throws Exception {
        Product p = products.save(product(cafe, "Latte", "bebida", "4.50"));

        mvc.perform(asAdmin(delete("/products/" + p.getId()), ""))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.message").value("Producto eliminado"))
            .andExpect(jsonPath("$.data").doesNotExist());

        mvc.perform(get("/products/" + p.getId())).andExpect(status().isNotFound());
        mvc.perform(get("/products")).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void deleteUnknownProductIs404() throws Exception {
        mvc.perform(asAdmin(delete("/products/999999"), ""))
            .andExpect(status().isNotFound());
    }
}
