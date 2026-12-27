package com.alfredontdev.coffeevibes.payments;

import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.orders.entity.DeliveryType;
import com.alfredontdev.coffeevibes.orders.entity.Order;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.payments.entity.Payment;
import com.alfredontdev.coffeevibes.payments.entity.PaymentStatus;
import com.alfredontdev.coffeevibes.payments.repository.PaymentRepository;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class PaymentRepositoryTest {

    @Autowired PaymentRepository payments;
    @Autowired OrderRepository orders;
    @Autowired UserRepository users;
    @Autowired EntityManager em;

    private Integer newOrder(String email) {
        Order order = new Order();
        order.setUserId(users.saveAndFlush(new User(email, "U", "h")).getId());
        order.setDeliveryType(DeliveryType.LOCAL);
        order.setSubtotal(new BigDecimal("11.00"));
        order.setDeliveryFee(BigDecimal.ZERO);
        order.setTotal(new BigDecimal("11.00"));
        return orders.saveAndFlush(order).getId();
    }

    @Test
    void storesSeveralAttemptsAndReadsThemBackInOrder() {
        Integer orderId = newOrder("pay-repo@x.com");
        Payment open = new Payment(orderId, new BigDecimal("11.00"));
        open.setMpPreferenceId("pref-1");
        payments.saveAndFlush(open);
        Payment charge = new Payment(orderId, new BigDecimal("11.00"));
        charge.setMpPaymentId("123");
        charge.setStatus(PaymentStatus.APPROVED);
        payments.saveAndFlush(charge);
        em.clear();

        assertThat(payments.findByOrderIdOrderByCreatedAtAscIdAsc(orderId))
                .extracting(Payment::getStatus).containsExactly(PaymentStatus.PENDING, PaymentStatus.APPROVED);
        assertThat(payments.findByOrderIdInOrderByCreatedAtAscIdAsc(List.of(orderId))).hasSize(2);
        assertThat(payments.findByMpPaymentId("123")).isPresent();
        assertThat(payments.existsByOrderId(orderId)).isTrue();
        assertThat(payments.existsByOrderId(orderId + 1000)).isFalse();
    }
}
