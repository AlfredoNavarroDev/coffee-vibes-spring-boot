package com.alfredontdev.coffeevibes.payments.controller;

import com.alfredontdev.coffeevibes.payments.dto.CreatePreferenceRequest;
import com.alfredontdev.coffeevibes.payments.dto.PaymentResponse;
import com.alfredontdev.coffeevibes.payments.dto.PreferenceResponse;
import com.alfredontdev.coffeevibes.payments.dto.VerifyResponse;
import com.alfredontdev.coffeevibes.payments.service.PaymentService;
import com.alfredontdev.coffeevibes.payments.service.WebhookSignature;
import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import com.alfredontdev.coffeevibes.shared.error.ErrorResponse;
import com.alfredontdev.coffeevibes.shared.error.UnauthorizedException;
import com.alfredontdev.coffeevibes.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/payments")
public class PaymentController {

    private final PaymentService service;
    private final WebhookSignature signature;

    public PaymentController(PaymentService service, WebhookSignature signature) {
        this.service = service;
        this.signature = signature;
    }

    @PostMapping("/create-preference")
    public ApiResponse<PreferenceResponse> createPreference(@Valid @RequestBody CreatePreferenceRequest request,
                                                            @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.createPreference(user.id(), request.orderId().intValue()), "Preferencia de pago creada");
    }

    @GetMapping("/{orderId}")
    public ApiResponse<PaymentResponse> get(@PathVariable Integer orderId,
                                            @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.get(user.id(), orderId));
    }

    @PostMapping("/verify/{orderId}")
    public ApiResponse<VerifyResponse> verify(@PathVariable Integer orderId,
                                              @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(service.verify(user.id(), orderId));
    }

    /** Public: authenticated by signature. Any non-2xx answer makes Mercado Pago retry. */
    @PostMapping("/webhook")
    public ApiResponse<Void> webhook(
            @RequestParam(name = "type", required = false) String type,
            @RequestParam(name = "data.id", required = false) String dataId,
            @RequestHeader(name = "x-signature", required = false) String xSignature,
            @RequestHeader(name = "x-request-id", required = false) String requestId) {
        if (!signature.isValid(xSignature, requestId, dataId)) {
            throw new UnauthorizedException("Firma inválida");
        }
        if ("payment".equals(type) && dataId != null && dataId.matches("\\d{1,18}")) {
            service.receive(Long.parseLong(dataId));
        }
        return new ApiResponse<>(true, null, null, null);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErrorResponse> handleBadId() {
        return invalid("orderId", "ID de pedido invalido");
    }

    /** The only body read here is create-preference, and Express answered any bad orderId this way. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorResponse> handleBadBody() {
        return invalid("orderId", "ID de pedido requerido");
    }

    private static ResponseEntity<ErrorResponse> invalid(String field, String message) {
        return ResponseEntity.badRequest().body(ErrorResponse.of("VALIDATION_ERROR", "Datos inválidos",
                List.of(new ErrorResponse.Detail(field, message))));
    }
}
