package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.service.OrderService;
import com.alfredontdev.coffeevibes.payments.gateway.GatewayPayment;
import com.alfredontdev.coffeevibes.payments.service.PaymentRecorder;
import com.alfredontdev.coffeevibes.shared.error.BadRequestException;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import java.math.BigDecimal;
import java.time.Instant;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Not @Transactional on purpose: the race only exists across real, concurrent transactions. */
@SpringBootTest
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
@ExtendWith(OutputCaptureExtension.class)
class PaymentConcurrencyE2ETest {

    private static final int ROUNDS = 10;

    @Autowired PaymentRecorder recorder;
    @Autowired OrderService orderService;
    @Autowired JdbcTemplate jdbc;

    private int userId;
    private final List<Integer> orderIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        userId = jdbc.queryForObject("insert into \"User\" (\"email\") values ('pay-race@x.com') returning \"id\"",
                Integer.class);
    }

    @AfterEach
    void cleanUp() {
        for (Integer id : orderIds) {
            jdbc.update("delete from \"Payment\" where \"orderId\" = ?", id);
            jdbc.update("delete from \"Order\" where \"id\" = ?", id);
        }
        jdbc.update("delete from \"User\" where \"id\" = ?", userId);
    }

    private int newOrder() {
        int id = jdbc.queryForObject("insert into \"Order\" (\"userId\", \"deliveryType\", \"subtotal\", \"total\") "
                + "values (?, 'LOCAL', 9.00, 9.00) returning \"id\"", Integer.class, userId);
        jdbc.update("insert into \"Payment\" (\"orderId\", \"mpPreferenceId\", \"amount\") values (?, 'p', 9.00)", id);
        orderIds.add(id);
        return id;
    }

    private static GatewayPayment approved(int orderId) {
        return new GatewayPayment("race-" + orderId, orderId, "approved", new BigDecimal("9.00"), "PEN", Instant.now());
    }

    private static void together(Runnable... actions) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(actions.length);
        try {
            CyclicBarrier barrier = new CyclicBarrier(actions.length);
            List<Future<?>> running = new ArrayList<>();
            for (Runnable action : actions) {
                running.add(pool.submit(() -> {
                    barrier.await();
                    action.run();
                    return null;
                }));
            }
            for (Future<?> f : running) f.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    private String orderStatus(int id) {
        return jdbc.queryForObject("select \"status\"::text from \"Order\" where \"id\" = ?", String.class, id);
    }

    private int rows(int orderId) {
        return jdbc.queryForObject("select count(*) from \"Payment\" where \"orderId\" = ?", Integer.class, orderId);
    }

    @Test
    void theSameChargeArrivingTwiceAtOnceIsStoredOnce() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            int id = newOrder();
            // without an open row both threads would insert: only the order lock keeps the second from failing
            if (round % 2 == 1) jdbc.update("delete from \"Payment\" where \"orderId\" = ?", id);

            together(() -> recorder.apply(approved(id)), () -> recorder.apply(approved(id)));

            assertThat(rows(id)).as("round %d", round).isEqualTo(1);
            assertThat(orderStatus(id)).isEqualTo("PAID");
        }
    }

    @Test
    void anApprovalRacingACancellationNeverPaysACancelledOrder(CapturedOutput output) throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            int id = newOrder();
            boolean[] cancelled = {false};

            together(() -> recorder.apply(approved(id)), () -> {
                try {
                    orderService.updateStatus(id, OrderStatus.CANCELLED);
                    cancelled[0] = true;
                } catch (BadRequestException alreadyPaid) {
                    // the approval won
                }
            });

            assertThat(orderStatus(id)).as("round %d", round).isEqualTo(cancelled[0] ? "CANCELLED" : "PAID");
            // a cancel that wins means the approval saw CANCELLED; otherwise it overwrote a PAID order unseen
            if (cancelled[0]) {
                assertThat(output).as("round %d", round).contains("Refund needed: payment race-" + id + " ");
            }
            assertThat(jdbc.queryForObject("select \"status\"::text from \"Payment\" where \"orderId\" = ?",
                    String.class, id)).isEqualTo("APPROVED");
        }
    }
}
