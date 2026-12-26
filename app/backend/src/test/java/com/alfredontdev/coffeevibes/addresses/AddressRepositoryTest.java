package com.alfredontdev.coffeevibes.addresses;

import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.addresses.entity.Address;
import com.alfredontdev.coffeevibes.addresses.repository.AddressRepository;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import jakarta.persistence.EntityManager;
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
class AddressRepositoryTest {

    @Autowired AddressRepository addresses;
    @Autowired UserRepository users;
    @Autowired EntityManager em;

    private Integer newUser(String email) {
        return users.saveAndFlush(new User(email, "U", "h")).getId();
    }

    private Integer newAddress(Integer userId, String street, boolean isDefault) {
        return addresses.saveAndFlush(new Address(userId, street, "Lima", null, isDefault)).getId();
    }

    @Test
    void listsOnlyTheUsersAddressesNewestFirst() {
        Integer mine = newUser("a@x.com");
        Integer older = newAddress(mine, "Uno", false);
        Integer newer = newAddress(mine, "Dos", false);
        newAddress(newUser("b@x.com"), "Ajena", false);

        assertThat(addresses.findByUserIdOrderByIdDesc(mine))
                .extracting(Address::getId)
                .containsExactly(newer, older);
    }

    @Test
    void unsetDefaultTouchesOnlyThatUser() {
        Integer mine = newUser("a@x.com");
        Integer other = newUser("b@x.com");
        Integer mineDefault = newAddress(mine, "Uno", true);
        Integer otherDefault = newAddress(other, "Dos", true);

        int changed = addresses.unsetDefault(mine, 0);
        em.clear();

        assertThat(changed).isEqualTo(1);
        assertThat(addresses.findById(mineDefault).orElseThrow().isDefault()).isFalse();
        assertThat(addresses.findById(otherDefault).orElseThrow().isDefault()).isTrue();
    }

    @Test
    void unsetDefaultSkipsTheAddressBeingEdited() {
        Integer mine = newUser("a@x.com");
        Integer kept = newAddress(mine, "Uno", true);

        assertThat(addresses.unsetDefault(mine, kept)).isZero();
        em.clear();

        assertThat(addresses.findById(kept).orElseThrow().isDefault()).isTrue();
    }

    @Test
    void lockByIdReturnsTheUser() {
        Integer id = newUser("a@x.com");

        assertThat(users.lockById(id)).map(User::getEmail).contains("a@x.com");
        assertThat(users.lockById(id + 1000)).isEmpty();
    }
}
