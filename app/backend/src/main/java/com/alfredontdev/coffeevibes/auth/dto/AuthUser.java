package com.alfredontdev.coffeevibes.auth.dto;

import com.alfredontdev.coffeevibes.users.entity.Role;

public record AuthUser(Integer id, String email, String name, Role role) {}
