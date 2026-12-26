package com.alfredontdev.coffeevibes.users.controller;

import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import com.alfredontdev.coffeevibes.users.dto.UserListItem;
import com.alfredontdev.coffeevibes.users.service.UserService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/users")
public class UserController {

    private final UserService service;

    public UserController(UserService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<UserListItem>> list() {
        return ApiResponse.ok(service.list());
    }
}
