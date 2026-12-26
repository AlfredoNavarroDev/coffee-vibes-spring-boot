package com.alfredontdev.coffeevibes.addresses;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.alfredontdev.coffeevibes.addresses.entity.Address;
import com.alfredontdev.coffeevibes.addresses.repository.AddressRepository;
import com.alfredontdev.coffeevibes.shared.security.JwtService;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Not @Transactional on purpose: the race only exists across real, concurrent transactions. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class AddressConcurrencyE2ETest {

    private static final int THREADS = 4;
    private static final int ROUNDS = 5;
    private static final int TIMEOUT_SECONDS = 10;

    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @Autowired AddressRepository addresses;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    private User user;
    private String bearer;

    @BeforeEach
    void setUp() {
        user = users.save(new User("address-race@x.com", "R", "h"));
        bearer = "Bearer " + jwt.generateToken(user.getId(), user.getEmail(), "CUSTOMER");
    }

    @AfterEach
    void cleanUp() {
        addresses.deleteAll(addresses.findByUserIdOrderByIdDesc(user.getId()));
        users.deleteById(user.getId());
    }

    private List<Integer> simultaneously(List<MockHttpServletRequestBuilder> requests) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(requests.size());
        try {
            CyclicBarrier barrier = new CyclicBarrier(requests.size());
            List<Future<Integer>> results = new ArrayList<>();
            for (MockHttpServletRequestBuilder request : requests) {
                results.add(pool.submit(() -> {
                    barrier.await();
                    return send(request);
                }));
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : results) statuses.add(f.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    private int send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON))
                .andReturn().getResponse().getStatus();
    }

    /** Returns once the request has finished or some database session is waiting for a lock. */
    private void awaitDoneOrBlocked(Future<?> request) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (!request.isDone()
                && jdbc.queryForObject("select count(*) from pg_locks where not granted", Integer.class) == 0) {
            assertThat(System.nanoTime()).as("request neither finished nor blocked").isLessThan(deadline);
            Thread.onSpinWait();
        }
    }

    private List<Integer> defaultIds() {
        return addresses.findByUserIdOrderByIdDesc(user.getId()).stream()
                .filter(Address::isDefault).map(Address::getId).toList();
    }

    @Test
    void concurrentDefaultCreatesAllSucceedAndLeaveOneDefault() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            List<MockHttpServletRequestBuilder> requests = new ArrayList<>();
            for (int t = 0; t < THREADS; t++) {
                requests.add(post("/addresses")
                        .content("{\"street\":\"Calle\",\"city\":\"Lima\",\"isDefault\":true}"));
            }

            assertThat(simultaneously(requests)).as("round %d", round).containsOnly(201);
            assertThat(defaultIds()).as("round %d defaults", round).hasSize(1);
        }
    }

    /** The test is the other writer and keeps its move uncommitted while the edit runs. */
    @Test
    void editingTheDefaultWhileMovingItDoesNotBringItBack() throws Exception {
        Integer old = addresses.save(new Address(user.getId(), "Uno", "Lima", null, true)).getId();
        Integer next = addresses.save(new Address(user.getId(), "Dos", "Lima", null, false)).getId();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Integer> edit = new TransactionTemplate(transactions).execute(tx -> {
                jdbc.queryForObject("select \"id\" from \"User\" where \"id\" = ? for update",
                        Integer.class, user.getId());
                jdbc.update("update \"Address\" set \"isDefault\" = false where \"id\" = ?", old);
                jdbc.update("update \"Address\" set \"isDefault\" = true where \"id\" = ?", next);
                Future<Integer> request = pool.submit(
                        () -> send(put("/addresses/" + old).content("{\"street\":\"Editada\"}")));
                awaitDoneOrBlocked(request);
                return request;
            });

            assertThat(edit.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(defaultIds()).containsExactly(next);
        } finally {
            pool.shutdownNow();
        }
    }
}
