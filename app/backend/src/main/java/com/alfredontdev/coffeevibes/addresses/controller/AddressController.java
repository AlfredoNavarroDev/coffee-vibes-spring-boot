package com.alfredontdev.coffeevibes.addresses.controller;

import com.alfredontdev.coffeevibes.addresses.dto.AddressResponse;
import com.alfredontdev.coffeevibes.addresses.dto.CreateAddressRequest;
import com.alfredontdev.coffeevibes.addresses.dto.UpdateAddressRequest;
import com.alfredontdev.coffeevibes.addresses.service.AddressService;
import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import com.alfredontdev.coffeevibes.shared.error.ErrorResponse;
import com.alfredontdev.coffeevibes.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/addresses")
public class AddressController {

    private final AddressService service;

    public AddressController(AddressService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<AddressResponse>> list(@AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.list(user.id()));
    }

    @GetMapping("/{id}")
    public ApiResponse<AddressResponse> get(@PathVariable Integer id,
                                            @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.get(id, user.id()));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AddressResponse> create(@Valid @RequestBody CreateAddressRequest request,
                                               @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.create(user.id(), request), "Direccion creada");
    }

    @PutMapping("/{id}")
    public ApiResponse<AddressResponse> update(@PathVariable Integer id,
                                               @Valid @RequestBody UpdateAddressRequest request,
                                               @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.update(id, user.id(), request), "Direccion actualizada");
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Integer id,
                                    @AuthenticationPrincipal AuthenticatedUser user) {
        service.delete(id, user.id());
        return ApiResponse.message("Direccion eliminada");
    }

    /** Express words this differently for addresses than the global handler does. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErrorResponse> handleBadId(MethodArgumentTypeMismatchException e) {
        return ResponseEntity.badRequest().body(ErrorResponse.of("VALIDATION_ERROR", "Datos inválidos",
                List.of(new ErrorResponse.Detail(e.getName(), "ID invalido"))));
    }
}
