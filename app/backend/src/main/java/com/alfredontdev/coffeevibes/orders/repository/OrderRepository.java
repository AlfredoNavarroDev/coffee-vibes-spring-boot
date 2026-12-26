package com.alfredontdev.coffeevibes.orders.repository;

import com.alfredontdev.coffeevibes.orders.entity.Order;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<Order, Integer> {

    List<Order> findAllByOrderByCreatedAtDescIdDesc();

    List<Order> findByUserIdOrderByCreatedAtDescIdDesc(Integer userId);

    /** Serializes status changes, so two cancellations cannot return the stock twice. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findForUpdateById(@Param("id") Integer id);
}
