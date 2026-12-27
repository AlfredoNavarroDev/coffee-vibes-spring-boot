package com.alfredontdev.coffeevibes.orders.controller;

import com.alfredontdev.coffeevibes.orders.dto.CreateOrderRequest;
import com.alfredontdev.coffeevibes.orders.dto.OrderResponse;
import com.alfredontdev.coffeevibes.orders.dto.UpdateOrderStatusRequest;
import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.orders.service.OrderService;
import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import com.alfredontdev.coffeevibes.shared.error.ErrorResponse;
import com.alfredontdev.coffeevibes.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/orders")
public class OrderController {

    private final OrderService service;

    public OrderController(OrderService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<OrderResponse>> list(@AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.list(user));
    }

    @GetMapping("/{id}")
    public ApiResponse<OrderResponse> get(@PathVariable Integer id,
                                          @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.get(id, user));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<OrderResponse> create(@Valid @RequestBody CreateOrderRequest request,
                                             @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.create(user.id(), request), "Pedido creado exitosamente");
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<OrderResponse> updateStatus(@PathVariable Integer id,
                                                   @Valid @RequestBody UpdateOrderStatusRequest request) {
        return ApiResponse.ok(service.updateStatus(id, OrderStatus.valueOf(request.status())),
                "Estado del pedido actualizado");
    }

    /** Same wording as the address routes. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErrorResponse> handleBadId(MethodArgumentTypeMismatchException e) {
        return ResponseEntity.badRequest().body(ErrorResponse.of("VALIDATION_ERROR", "Datos inválidos",
                List.of(new ErrorResponse.Detail(e.getName(), "ID invalido"))));
    }
}
