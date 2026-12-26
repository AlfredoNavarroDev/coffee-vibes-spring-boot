package com.alfredontdev.coffeevibes.auth.controller;

import com.alfredontdev.coffeevibes.auth.dto.AuthResponse;
import com.alfredontdev.coffeevibes.auth.dto.GoogleLoginRequest;
import com.alfredontdev.coffeevibes.auth.dto.LoginRequest;
import com.alfredontdev.coffeevibes.auth.dto.ProfileResponse;
import com.alfredontdev.coffeevibes.auth.dto.RegisterRequest;
import com.alfredontdev.coffeevibes.auth.service.AuthService;
import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import com.alfredontdev.coffeevibes.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService service;

    public AuthController(AuthService service) {
        this.service = service;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.ok(service.register(request), "Registro exitoso");
    }

    @PostMapping("/login")
    public ApiResponse<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok(service.login(request), "Login exitoso");
    }

    @PostMapping("/google")
    public ApiResponse<AuthResponse> google(@Valid @RequestBody GoogleLoginRequest request) {
        return ApiResponse.ok(service.googleLogin(request), "Login con Google exitoso");
    }

    @GetMapping("/me")
    public ApiResponse<ProfileResponse> me(@AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.profile(user.id()));
    }
}
