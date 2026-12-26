package com.alfredontdev.coffeevibes.catalog;

import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.category;
import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.product;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
@Transactional
class CategoryE2ETest {

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;

    private String admin() { return "Bearer " + jwt.generateToken(1, "admin@x.com", "ADMIN"); }

    private String customer() { return "Bearer " + jwt.generateToken(2, "c@x.com", "CUSTOMER"); }

    @Test
    void listIsPublicOrderedByNameWithOnlyActiveProductIds() throws Exception {
        Category cafe = categories.save(category("Café", "cafe"));
        categories.save(category("Accesorios", "accesorios"));
        Product visible = products.save(product(cafe, "Visible", "grano", "10.00"));
        Product hidden = product(cafe, "Oculto", "grano", "9.00");
        hidden.setIsActive(false);
        products.save(hidden);

        mvc.perform(get("/categories"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.data[0].name").value("Accesorios"))
            .andExpect(jsonPath("$.data[0].products").isEmpty())
            .andExpect(jsonPath("$.data[1].name").value("Café"))
            .andExpect(jsonPath("$.data[1].products.length()").value(1))
            .andExpect(jsonPath("$.data[1].products[0].id").value(visible.getId()));
    }

    @Test
    void createAsAdminReturns201WithSlugAndNoProductsKey() throws Exception {
        mvc.perform(post("/categories").header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Café Molido\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.message").value("Categoría creada"))
            .andExpect(jsonPath("$.data.slug").value("cafe-molido"))
            .andExpect(jsonPath("$.data.products").doesNotExist());
    }

    @Test
    void createWithoutTokenIs401() throws Exception {
        mvc.perform(post("/categories").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\"}"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @Test
    void createAsCustomerIs403() throws Exception {
        mvc.perform(post("/categories").header("Authorization", customer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
    }

    @Test
    void createWithBlankNameIs400WithDetails() throws Exception {
        mvc.perform(post("/categories").header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"  \"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.error.message").value("Datos inválidos"))
            .andExpect(jsonPath("$.error.details[0].field").value("name"))
            .andExpect(jsonPath("$.error.details[0].message").value("Nombre requerido"));
    }

    @Test
    void createDuplicateSlugIs409() throws Exception {
        categories.save(category("Café", "cafe"));

        mvc.perform(post("/categories").header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"cafe\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.code").value("CONFLICT"))
            .andExpect(jsonPath("$.error.message").value("La categoría ya existe"));
    }

    @Test
    void updateRenamesAndRegeneratesSlug() throws Exception {
        Category c = categories.save(category("Cafe", "cafe"));

        mvc.perform(put("/categories/" + c.getId()).header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Té Verde\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.message").value("Categoría actualizada"))
            .andExpect(jsonPath("$.data.name").value("Té Verde"))
            .andExpect(jsonPath("$.data.slug").value("te-verde"));
    }

    @Test
    void updateUnknownIs404() throws Exception {
        mvc.perform(put("/categories/999999").header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\"}"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error.code").value("NOT_FOUND"))
            .andExpect(jsonPath("$.error.message").value("Categoría no encontrada"));
    }

    @Test
    void updateToExistingNameIs409() throws Exception {
        categories.save(category("Café", "cafe"));
        Category te = categories.save(category("Té", "te"));

        mvc.perform(put("/categories/" + te.getId()).header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Café\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.error.message").value("Ya existe una categoría con ese nombre"));
    }

    @Test
    void nonNumericIdIs400() throws Exception {
        mvc.perform(put("/categories/abc").header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    @Test
    void createWithANameWithoutLettersOrDigitsIs400() throws Exception {
        mvc.perform(post("/categories").header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"!!!\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.error.details[0].field").value("name"))
            .andExpect(jsonPath("$.error.details[0].message").value("Nombre inválido"));
    }

    @Test
    void updateToANameWithoutLettersOrDigitsIs400() throws Exception {
        Category c = categories.save(category("Cafe", "cafe"));

        mvc.perform(put("/categories/" + c.getId()).header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"!!!\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.error.details[0].field").value("name"))
            .andExpect(jsonPath("$.error.details[0].message").value("Nombre inválido"));
    }
}
