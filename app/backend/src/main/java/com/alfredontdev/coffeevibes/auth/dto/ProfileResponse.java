package com.alfredontdev.coffeevibes.auth.dto;

import com.alfredontdev.coffeevibes.users.entity.Role;
import java.time.Instant;

public record ProfileResponse(
        Integer id,
        String email,
        String name,
        Role role,
        String phone,
        String googleId,
        Instant createdAt) {}
