package com.alfredontdev.coffeevibes.orders;

import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.catalog.CatalogFixtures;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.entity.ProductModifier;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.orders.entity.DeliveryType;
import com.alfredontdev.coffeevibes.orders.entity.Order;
import com.alfredontdev.coffeevibes.orders.entity.OrderItem;
import com.alfredontdev.coffeevibes.orders.entity.OrderItemModifier;
import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.repository.OrderRepository;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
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
class OrderRepositoryTest {

    @Autowired OrderRepository orders;
    @Autowired ProductRepository products;
    @Autowired UserRepository users;
    @Autowired EntityManager em;

    private Product newProduct(int stock, boolean active) {
        var category = CatalogFixtures.category("Pedidos", "pedidos");
        em.persist(category);
        Product product = CatalogFixtures.product(category, "Latte", "bebida", "10.00");
        product.setStock(stock);
        product.setIsActive(active);
        return products.saveAndFlush(product);
    }

    private Integer stockOf(Integer id) {
        em.clear();
        return products.findById(id).orElseThrow().getStock();
    }

    private Integer newUser(String email) {
        return users.saveAndFlush(new User(email, "U", "h")).getId();
    }

    private static Order localOrder(Integer userId) {
        Order order = new Order();
        order.setUserId(userId);
        order.setDeliveryType(DeliveryType.LOCAL);
        order.setSubtotal(new BigDecimal("11.00"));
        order.setDeliveryFee(new BigDecimal("0.00"));
        order.setTotal(new BigDecimal("11.00"));
        return order;
    }

    @Test
    void takeStockOnlyWhenThereIsEnough() {
        Integer id = newProduct(3, true).getId();

        assertThat(products.takeStock(id, 2, Instant.now())).isEqualTo(1);
        assertThat(products.takeStock(id, 2, Instant.now())).isZero();
        assertThat(stockOf(id)).isEqualTo(1);
    }

    @Test
    void takeStockIgnoresInactiveProducts() {
        Integer id = newProduct(5, false).getId();

        assertThat(products.takeStock(id, 2, Instant.now())).isZero();
        assertThat(stockOf(id)).isEqualTo(5);
    }

    @Test
    void returnStockAddsEvenWhenInactive() {
        Integer id = newProduct(0, false).getId();

        assertThat(products.returnStock(id, 2, Instant.now())).isEqualTo(1);
        assertThat(stockOf(id)).isEqualTo(2);
    }

    @Test
    void savesAnOrderWithItsLinesAndListsNewestFirst() {
        Product product = newProduct(3, true);
        ProductModifier extra = new ProductModifier(product, "Leche de avena", new BigDecimal("1.00"));
        em.persist(extra);
        Integer mine = newUser("a@x.com");

        Order older = localOrder(mine);
        OrderItem item = new OrderItem();
        item.setProduct(product);
        item.setProductName("Latte");
        item.setQuantity(1);
        item.setUnitPrice(new BigDecimal("11.00"));
        item.setTotalPrice(new BigDecimal("11.00"));
        item.addModifier(new OrderItemModifier(extra.getId(), "Leche de avena", new BigDecimal("1.00")));
        older.addItem(item);
        orders.save(older);
        Order newer = orders.save(localOrder(mine));
        Integer other = newUser("b@x.com");
        em.flush();
        em.clear();

        var found = orders.findByUserIdOrderByCreatedAtDescIdDesc(mine);

        assertThat(found).extracting(Order::getId).containsExactly(newer.getId(), older.getId());
        assertThat(found.get(1).getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(found.get(1).getItems()).singleElement().satisfies(line ->
                assertThat(line.getModifiers())
                        .extracting(OrderItemModifier::getModifierName)
                        .containsExactly("Leche de avena"));
        assertThat(orders.findByUserIdOrderByCreatedAtDescIdDesc(other)).isEmpty();
    }

    @Test
    void findsOnlyTheIdsOfThatStatusCreatedBeforeTheCutoff() {
        Integer mine = newUser("expiry@x.com");
        Order pending = orders.save(localOrder(mine));
        Order paid = localOrder(mine);
        paid.setStatus(OrderStatus.PAID);
        orders.saveAndFlush(paid);

        assertThat(orders.findIdsByStatusCreatedBefore(OrderStatus.PENDING, Instant.now().plusSeconds(60)))
                .containsExactly(pending.getId());
        assertThat(orders.findIdsByStatusCreatedBefore(OrderStatus.PENDING, Instant.now().minusSeconds(60)))
                .isEmpty();
    }
}
