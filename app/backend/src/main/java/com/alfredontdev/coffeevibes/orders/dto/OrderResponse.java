package com.alfredontdev.coffeevibes.orders.dto;

import com.alfredontdev.coffeevibes.addresses.dto.AddressResponse;
import com.alfredontdev.coffeevibes.catalog.dto.ModifierResponse;
import com.alfredontdev.coffeevibes.catalog.dto.ProductResponse;
import com.alfredontdev.coffeevibes.catalog.dto.SizeResponse;
import com.alfredontdev.coffeevibes.orders.entity.DeliveryType;
import com.alfredontdev.coffeevibes.orders.entity.OrderStatus;
import com.alfredontdev.coffeevibes.payments.dto.PaymentResponse;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * One shape for the three Express variants. A null component is omitted; Optional.empty() is written as
 * JSON null (for "address" on LOCAL orders and "payment" before any attempt).
 */
public record OrderResponse(
        Integer id,
        Integer userId,
        @JsonInclude(JsonInclude.Include.NON_NULL) UserSummary user,
        Integer addressId,
        @JsonInclude(JsonInclude.Include.NON_NULL) Optional<AddressResponse> address,
        DeliveryType deliveryType,
        OrderStatus status,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal subtotal,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal deliveryFee,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal total,
        String notes,
        Instant createdAt,
        Instant updatedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<Item> items,
        @JsonInclude(JsonInclude.Include.NON_NULL) Optional<PaymentResponse> payment) {

    public record UserSummary(Integer id, String name, String email) {}

    public record Item(
            Integer id,
            Integer orderId,
            Integer productId,
            Integer productSizeId,
            Integer quantity,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal unitPrice,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal totalPrice,
            ProductResponse product,
            SizeResponse productSize,
            List<Modifier> modifiers) {}

    public record Modifier(
            Integer id,
            Integer orderItemId,
            Integer modifierId,
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal extraPrice,
            ModifierResponse modifier) {}
}
