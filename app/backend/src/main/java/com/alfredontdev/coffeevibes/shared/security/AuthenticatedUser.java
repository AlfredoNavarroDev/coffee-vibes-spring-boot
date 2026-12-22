package com.alfredontdev.coffeevibes.shared.security;

public record AuthenticatedUser(Integer id, String email, String role) {}
