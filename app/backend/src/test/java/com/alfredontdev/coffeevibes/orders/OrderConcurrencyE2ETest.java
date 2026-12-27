package com.alfredontdev.coffeevibes.orders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Not @Transactional on purpose: the race only exists across real, concurrent transactions. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class OrderConcurrencyE2ETest {

    private static final int THREADS = 4;
    private static final int ROUNDS = 5;
    private static final int TIMEOUT_SECONDS = 10;

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;
    @Autowired JdbcTemplate jdbc;

    /** One buyer per thread: the user row lock must not be what serializes the orders. */
    private final List<User> buyers = new ArrayList<>();
    private Category category;
    private Product muffin;

    @BeforeEach
    void setUp() {
        for (int t = 0; t < THREADS; t++) {
            buyers.add(users.save(new User("order-race-" + t + "@x.com", "R", "h")));
        }
        category = categories.save(CatalogFixtures.category("Order race", "order-race"));
        muffin = products.save(CatalogFixtures.product(category, "Muffin", "bebida", "4.50"));
    }

    @AfterEach
    void cleanUp() {
        for (User buyer : buyers) {
            String mine = "select \"id\" from \"Order\" where \"userId\" = ?";
            jdbc.update("delete from \"OrderItem\" where \"orderId\" in (" + mine + ")", buyer.getId());
            jdbc.update("delete from \"Order\" where \"userId\" = ?", buyer.getId());
            jdbc.update("delete from \"User\" where \"id\" = ?", buyer.getId());
        }
        jdbc.update("delete from \"Product\" where \"id\" = ?", muffin.getId());
        jdbc.update("delete from \"Category\" where \"id\" = ?", category.getId());
    }

    private MockHttpServletRequestBuilder as(User user, String role, MockHttpServletRequestBuilder request,
                                             String body) {
        return request.header("Authorization", "Bearer " + jwt.generateToken(user.getId(), user.getEmail(), role))
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletRequestBuilder order(User buyer, int quantity) {
        return as(buyer, "CUSTOMER", post("/orders"), "{\"deliveryType\":\"LOCAL\",\"items\":[{\"productId\":"
                + muffin.getId() + ",\"quantity\":" + quantity + "}]}");
    }

    private List<Integer> simultaneously(List<MockHttpServletRequestBuilder> requests) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(requests.size());
        try {
            CyclicBarrier barrier = new CyclicBarrier(requests.size());
            List<Future<Integer>> results = new ArrayList<>();
            for (MockHttpServletRequestBuilder request : requests) {
                results.add(pool.submit(() -> {
                    barrier.await();
                    return mvc.perform(request).andReturn().getResponse().getStatus();
                }));
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : results) statuses.add(f.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    private void setStock(int stock) {
        jdbc.update("update \"Product\" set \"stock\" = ? where \"id\" = ?", stock, muffin.getId());
    }

    private int stock() {
        return jdbc.queryForObject("select \"stock\" from \"Product\" where \"id\" = ?", Integer.class,
                muffin.getId());
    }

    @Test
    void theLastUnitsAreSoldOnce() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            setStock(1);

            assertThat(simultaneously(buyers.stream().map(b -> order(b, 1)).toList()))
                    .as("round %d", round).containsExactlyInAnyOrder(201, 400, 400, 400);
            assertThat(stock()).as("round %d stock", round).isZero();
        }
    }

    @Test
    void simultaneousCancellationsReturnTheStockOnce() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            setStock(2);
            String created = mvc.perform(order(buyers.get(0), 2)).andReturn().getResponse().getContentAsString();
            int id = JsonPath.read(created, "$.data.id");

            List<MockHttpServletRequestBuilder> cancels = buyers.stream()
                    .map(b -> as(b, "ADMIN", patch("/orders/" + id + "/status"), "{\"status\":\"CANCELLED\"}"))
                    .toList();

            assertThat(simultaneously(cancels)).as("round %d", round)
                    .containsExactlyInAnyOrder(200, 400, 400, 400);
            assertThat(stock()).as("round %d stock", round).isEqualTo(2);
        }
    }
}
