package com.alfredontdev.coffeevibes.catalog;

import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.category;
import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.product;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.entity.ProductModifier;
import com.alfredontdev.coffeevibes.catalog.entity.ProductSize;
import com.alfredontdev.coffeevibes.catalog.entity.Size;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
@Transactional
class ProductReadE2ETest {

    @Autowired MockMvc mvc;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;
    @Autowired EntityManager em;

    @Test
    void unacceptableAcceptHeaderIs406JsonEnvelope() throws Exception {
        mvc.perform(get("/products").accept(org.springframework.http.MediaType.APPLICATION_XML))
            .andExpect(status().isNotAcceptable())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                    .contentTypeCompatibleWith(org.springframework.http.MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error.code").value("NOT_ACCEPTABLE"));
    }

    @Test
    void listIsPublicActiveOnlyNewestFirstWithPagination() throws Exception {
        Category cafe = categories.save(category("Café", "cafe"));
        products.save(product(cafe, "Primero", "grano", "10.00"));
        products.save(product(cafe, "Segundo", "grano", "11.00"));
        Product hidden = product(cafe, "Oculto", "grano", "12.00");
        hidden.setIsActive(false);
        products.save(hidden);

        mvc.perform(get("/products"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data.length()").value(2))
            .andExpect(jsonPath("$.data[0].name").value("Segundo"))
            .andExpect(jsonPath("$.data[1].name").value("Primero"))
            .andExpect(jsonPath("$.data[0].category.slug").value("cafe"))
            .andExpect(jsonPath("$.pagination.page").value(1))
            .andExpect(jsonPath("$.pagination.limit").value(20))
            .andExpect(jsonPath("$.pagination.total").value(2))
            .andExpect(jsonPath("$.pagination.totalPages").value(1));
    }

    @Test
    void listFiltersByCategoryAndProductType() throws Exception {
        Category cafe = categories.save(category("Café", "cafe"));
        Category acc = categories.save(category("Accesorios", "accesorios"));
        products.save(product(cafe, "Grano", "grano", "10.00"));
        products.save(product(cafe, "Molido", "molido", "10.00"));
        products.save(product(acc, "Taza", "accesorio", "5.00"));

        mvc.perform(get("/products").param("categoryId", String.valueOf(cafe.getId())).param("productType", "molido"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.length()").value(1))
            .andExpect(jsonPath("$.data[0].name").value("Molido"));
    }

    @Test
    void listPaginates() throws Exception {
        Category cafe = categories.save(category("Café", "cafe"));
        for (int i = 1; i <= 3; i++) {
            products.save(product(cafe, "P" + i, "grano", "1.00"));
        }

        mvc.perform(get("/products").param("page", "2").param("limit", "2"))
            .andExpect(jsonPath("$.data.length()").value(1))
            .andExpect(jsonPath("$.pagination.page").value(2))
            .andExpect(jsonPath("$.pagination.limit").value(2))
            .andExpect(jsonPath("$.pagination.total").value(3))
            .andExpect(jsonPath("$.pagination.totalPages").value(2));
    }

    @Test
    void listWithNonNumericCategoryIdIs400() throws Exception {
        mvc.perform(get("/products").param("categoryId", "abc"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.error.details[0].field").value("categoryId"));
    }

    @Test
    void detailIncludesCategorySizesAndModifiers() throws Exception {
        Category cafe = categories.save(category("Café", "cafe"));
        Product latte = product(cafe, "Latte", "bebida", "4.5");
        latte.setHasSizes(true);
        latte.setDescription("Con leche");
        products.save(latte);
        // Persisted LARGE before SMALL and "Syrup" before "Extra shot": response must follow id order.
        em.persist(new ProductSize(latte, Size.LARGE, new BigDecimal("5.5")));
        em.persist(new ProductSize(latte, Size.SMALL, new BigDecimal("3.5")));
        em.persist(new ProductModifier(latte, "Syrup", new BigDecimal("0.3")));
        em.persist(new ProductModifier(latte, "Extra shot", new BigDecimal("0.8")));
        em.flush();
        em.clear();

        mvc.perform(get("/products/" + latte.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.name").value("Latte"))
            .andExpect(jsonPath("$.data.hasSizes").value(true))
            .andExpect(jsonPath("$.data.isActive").value(true))
            .andExpect(jsonPath("$.data.basePrice").value("4.50"))
            .andExpect(jsonPath("$.data.category.name").value("Café"))
            .andExpect(jsonPath("$.data.sizes.length()").value(2))
            .andExpect(jsonPath("$.data.sizes[0].size").value("LARGE"))
            .andExpect(jsonPath("$.data.sizes[1].size").value("SMALL"))
            .andExpect(jsonPath("$.data.sizes[1].price").value("3.50"))
            .andExpect(jsonPath("$.data.sizes[1].productId").value(latte.getId()))
            .andExpect(jsonPath("$.data.modifiers[0].name").value("Syrup"))
            .andExpect(jsonPath("$.data.modifiers[1].name").value("Extra shot"))
            .andExpect(jsonPath("$.data.modifiers[1].extraPrice").value("0.80"));
    }

    @Test
    void detailOfUnknownProductIs404() throws Exception {
        mvc.perform(get("/products/999999"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("NOT_FOUND"))
            .andExpect(jsonPath("$.error.message").value("Producto no encontrado"));
    }

    @Test
    void detailOfInactiveProductIs404() throws Exception {
        Category cafe = categories.save(category("Café", "cafe"));
        Product hidden = product(cafe, "Oculto", "grano", "12.00");
        hidden.setIsActive(false);
        products.save(hidden);

        mvc.perform(get("/products/" + hidden.getId()))
            .andExpect(status().isNotFound());
    }

    @Test
    void detailWithNonNumericIdIs400() throws Exception {
        mvc.perform(get("/products/abc"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.error.details[0].field").value("id"));
    }
}
