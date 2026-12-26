package com.alfredontdev.coffeevibes.users.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.admin")
public record AdminProperties(String email, String password, String name) {

    /** The generated toString would print the password wherever the record gets logged. */
    @Override
    public String toString() {
        return "AdminProperties[email=" + email + ", name=" + name + "]";
    }
}
