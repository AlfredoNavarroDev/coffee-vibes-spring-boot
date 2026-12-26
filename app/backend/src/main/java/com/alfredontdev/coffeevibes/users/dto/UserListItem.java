package com.alfredontdev.coffeevibes.users.dto;

import com.alfredontdev.coffeevibes.users.entity.Role;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

public record UserListItem(
        Integer id,
        String email,
        String name,
        Role role,
        String phone,
        String googleId,
        Instant createdAt,
        Instant updatedAt,
        @JsonProperty("_count") Counts count) {

    public record Counts(long orders, long addresses) {}
}
