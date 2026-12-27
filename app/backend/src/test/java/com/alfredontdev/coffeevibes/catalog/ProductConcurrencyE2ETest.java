package com.alfredontdev.coffeevibes.catalog;

import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.category;
import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.product;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Not @Transactional on purpose. Hibernate's UPDATE writes every column, so without a row lock a
 * concurrent PUT (name) and PATCH (stock) can overwrite each other with a stale value.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class ProductConcurrencyE2ETest {

    private static final int ROUNDS = 40;

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;

    private Category cafe;
    private Product p;

    @AfterEach
    void cleanUp() {
        if (p != null) products.delete(p);
        if (cafe != null) categories.delete(cafe);
    }

    @Test
    void concurrentPutAndStockPatchBothPersist() throws Exception {
        String admin = "Bearer " + jwt.generateToken(1, "admin@x.com", "ADMIN");
        cafe = categories.save(category("Café", "cafe"));
        p = products.save(product(cafe, "Inicial", "bebida", "4.50"));
        int id = p.getId();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 1; round <= ROUNDS; round++) {
                String name = "Nombre " + round;
                int stock = round;
                CyclicBarrier barrier = new CyclicBarrier(2);
                Future<Integer> putCall = pool.submit(() -> {
                    barrier.await();
                    return mvc.perform(put("/products/" + id).header("Authorization", admin)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"name\":\"" + name + "\"}"))
                            .andReturn().getResponse().getStatus();
                });
                Future<Integer> patchCall = pool.submit(() -> {
                    barrier.await();
                    return mvc.perform(patch("/products/" + id + "/stock").header("Authorization", admin)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"stock\":" + stock + "}"))
                            .andReturn().getResponse().getStatus();
                });

                assertThat(putCall.get()).as("round %d PUT", round).isEqualTo(200);
                assertThat(patchCall.get()).as("round %d PATCH", round).isEqualTo(200);
                Product reloaded = products.findById(id).orElseThrow();
                assertThat(reloaded.getName()).as("round %d name", round).isEqualTo(name);
                assertThat(reloaded.getStock()).as("round %d stock", round).isEqualTo(stock);
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
