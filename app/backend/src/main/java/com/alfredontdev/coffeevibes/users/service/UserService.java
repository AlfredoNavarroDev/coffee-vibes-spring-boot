package com.alfredontdev.coffeevibes.users.service;

import com.alfredontdev.coffeevibes.users.dto.UserListItem;
import com.alfredontdev.coffeevibes.users.entity.User;
import com.alfredontdev.coffeevibes.users.repository.UserCounts;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final UserRepository users;

    public UserService(UserRepository users) {
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<UserListItem> list() {
        List<User> all = users.findAll(NEWEST_FIRST);
        Map<Integer, UserCounts> counts = users.findCounts().stream()
                .collect(Collectors.toMap(UserCounts::getUserId, Function.identity()));
        return all.stream().map(u -> item(u, counts.get(u.getId()))).toList();
    }

    private static UserListItem item(User u, UserCounts c) {
        var count = c == null
                ? new UserListItem.Counts(0, 0)
                : new UserListItem.Counts(c.getOrders(), c.getAddresses());
        return new UserListItem(u.getId(), u.getEmail(), u.getName(), u.getRole(), u.getPhone(), u.getGoogleId(),
                u.getCreatedAt().toInstant(ZoneOffset.UTC), u.getUpdatedAt().toInstant(ZoneOffset.UTC), count);
    }
}
