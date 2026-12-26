package com.alfredontdev.coffeevibes.users;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import com.alfredontdev.coffeevibes.users.entity.Role;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserCounts;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class UserRepositoryTest {

    @Autowired UserRepository users;
    @Autowired EntityManager em;

    @Test
    void mapsUserWithNativeRoleEnumAndTimestamps() {
        User admin = new User("admin@x.com", "Admin", "hash");
        admin.setRole(Role.ADMIN);
        admin.setGoogleId("g-1");
        users.saveAndFlush(admin);
        em.clear();

        User loaded = users.findByEmail("admin@x.com").orElseThrow();

        assertThat(loaded.getRole()).isEqualTo(Role.ADMIN);
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getUpdatedAt()).isNotNull();
        assertThat(users.findByGoogleId("g-1")).isPresent();
        assertThat(users.findByEmail("ADMIN@x.com")).map(User::getEmail).contains("admin@x.com");
    }

    @Test
    void newUserDefaultsToCustomer() {
        User saved = users.saveAndFlush(new User("c@x.com", null, null));

        assertThat(saved.getRole()).isEqualTo(Role.CUSTOMER);
    }

    @Test
    void duplicateEmailViolatesTheUniqueIndex() {
        users.saveAndFlush(new User("c@x.com", "A", "h"));

        assertThatThrownBy(() -> users.saveAndFlush(new User("c@x.com", "B", "h")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void countsOrdersAndAddressesPerUser() {
        User buyer = users.saveAndFlush(new User("buyer@x.com", "B", "h"));
        User idle = users.saveAndFlush(new User("idle@x.com", "I", "h"));
        for (int i = 0; i < 2; i++) {
            em.createNativeQuery("insert into \"Address\" (\"userId\", \"street\", \"city\") values (:u, 's', 'c')")
                    .setParameter("u", buyer.getId()).executeUpdate();
        }
        em.createNativeQuery("insert into \"Order\" (\"userId\", \"deliveryType\", \"subtotal\", \"total\", \"updatedAt\") "
                        + "values (:u, 'LOCAL', 1, 1, now())")
                .setParameter("u", buyer.getId()).executeUpdate();

        assertThat(users.findCounts())
                .extracting(UserCounts::getUserId, UserCounts::getOrders, UserCounts::getAddresses)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(buyer.getId(), 1L, 2L),
                        org.assertj.core.groups.Tuple.tuple(idle.getId(), 0L, 0L));
    }
}
