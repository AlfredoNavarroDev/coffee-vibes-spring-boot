package com.alfredontdev.coffeevibes.users;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.users.dto.UserListItem;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserCounts;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import com.alfredontdev.coffeevibes.users.service.UserService;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock UserRepository users;
    @InjectMocks UserService service;

    private static User user(int id) {
        User u = new User("u" + id + "@x.com", "U" + id, "secret-hash");
        u.setId(id);
        u.setCreatedAt(LocalDateTime.of(2026, 1, 1, 10, 0));
        u.setUpdatedAt(LocalDateTime.of(2026, 1, 2, 10, 0));
        return u;
    }

    private static UserCounts counts(int id, long orders, long addresses) {
        return new UserCounts() {
            public Integer getUserId() { return id; }
            public Long getOrders() { return orders; }
            public Long getAddresses() { return addresses; }
        };
    }

    @Test
    void listKeepsNewestFirstAndAttachesCounts() {
        when(users.findAll(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))))
                .thenReturn(List.of(user(2), user(1)));
        when(users.findCounts()).thenReturn(List.of(counts(1, 3, 1)));

        List<UserListItem> result = service.list();

        assertThat(result).extracting(UserListItem::id).containsExactly(2, 1);
        assertThat(result.get(0).count()).isEqualTo(new UserListItem.Counts(0, 0));
        assertThat(result.get(1).count()).isEqualTo(new UserListItem.Counts(3, 1));
    }
}
