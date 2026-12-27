package com.alfredontdev.coffeevibes.payments.repository;

import com.alfredontdev.coffeevibes.payments.entity.Payment;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentRepository extends JpaRepository<Payment, Integer> {

    Optional<Payment> findByMpPaymentId(String mpPaymentId);

    boolean existsByOrderId(Integer orderId);

    List<Payment> findByOrderIdOrderByCreatedAtAscIdAsc(Integer orderId);

    List<Payment> findByOrderIdInOrderByCreatedAtAscIdAsc(Collection<Integer> orderIds);
}
