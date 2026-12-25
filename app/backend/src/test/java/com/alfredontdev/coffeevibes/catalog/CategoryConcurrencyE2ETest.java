package com.alfredontdev.coffeevibes.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import java.util.ArrayList;
import java.util.List;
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

/** Not @Transactional on purpose: the race only exists across real, concurrent transactions. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class CategoryConcurrencyE2ETest {

    private static final int THREADS = 4;
    private static final int ROUNDS = 5;

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;

    @AfterEach
    void cleanUp() {
        products.deleteAll();
        categories.deleteAll();
    }

    @Test
    void concurrentCreatesOfTheSameNameYieldOne201AndTheRest409() throws Exception {
        String admin = "Bearer " + jwt.generateToken(1, "admin@x.com", "ADMIN");
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                String name = "Carrera " + round;
                CyclicBarrier barrier = new CyclicBarrier(THREADS);
                List<Future<Integer>> results = new ArrayList<>();
                for (int t = 0; t < THREADS; t++) {
                    results.add(pool.submit(() -> {
                        barrier.await();
                        return mvc.perform(post("/categories").header("Authorization", admin)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"name\":\"" + name + "\"}"))
                                .andReturn().getResponse().getStatus();
                    }));
                }
                List<Integer> statuses = new ArrayList<>();
                for (Future<Integer> f : results) statuses.add(f.get());

                assertThat(statuses).as("round %d statuses", round)
                        .containsOnly(201, 409)
                        .filteredOn(s -> s == 201).hasSize(1);
                assertThat(categories.findBySlug("carrera-" + round)).isPresent();
            }
            assertThat(categories.count()).isEqualTo(ROUNDS);
        } finally {
            pool.shutdownNow();
        }
    }
}
