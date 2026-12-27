package com.alfredontdev.coffeevibes.orders.service;

import com.alfredontdev.coffeevibes.addresses.dto.AddressResponse;
import com.alfredontdev.coffeevibes.catalog.dto.ModifierResponse;
import com.alfredontdev.coffeevibes.catalog.dto.SizeResponse;
import com.alfredontdev.coffeevibes.catalog.mapper.ProductMapper;
import com.alfredontdev.coffeevibes.orders.dto.OrderResponse;
import com.alfredontdev.coffeevibes.orders.entity.DeliveryType;
import com.alfredontdev.coffeevibes.orders.entity.Order;
import com.alfredontdev.coffeevibes.payments.dto.PaymentResponse;
import com.alfredontdev.coffeevibes.users.entity.User;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Call inside a transaction. Names, size, extras and address come from the copies on the order. */
@Component
public class OrderMapper {

    private final ProductMapper products;

    public OrderMapper(ProductMapper products) {
        this.products = products;
    }

    public OrderResponse flat(Order o) {
        return build(o, null, null, null, null);
    }

    public OrderResponse created(Order o) {
        return build(o, null, null, items(o), Optional.empty());
    }

    public OrderResponse detailed(Order o, User user, Optional<PaymentResponse> payment) {
        AddressResponse address = o.getDeliveryType() == DeliveryType.DELIVERY
                ? new AddressResponse(o.getAddressId(), o.getUserId(), o.getDeliveryStreet(),
                        o.getDeliveryCity(), o.getDeliveryReference(), false)
                : null;
        return build(o, new OrderResponse.UserSummary(user.getId(), user.getName(), user.getEmail()),
                Optional.ofNullable(address), items(o), payment);
    }

    private OrderResponse build(Order o, OrderResponse.UserSummary user, Optional<AddressResponse> address,
                                List<OrderResponse.Item> items, Optional<PaymentResponse> payment) {
        return new OrderResponse(o.getId(), o.getUserId(), user, o.getAddressId(), address,
                o.getDeliveryType(), o.getStatus(), money(o.getSubtotal()), money(o.getDeliveryFee()),
                money(o.getTotal()), o.getNotes(), o.getCreatedAt(), o.getUpdatedAt(), items, payment);
    }

    private List<OrderResponse.Item> items(Order o) {
        return o.getItems().stream().map(i -> {
            Integer productId = i.getProduct().getId();
            SizeResponse size = i.getSize() == null ? null
                    : new SizeResponse(i.getProductSizeId(), productId, i.getSize(), money(i.getUnitPrice()));
            List<OrderResponse.Modifier> modifiers = i.getModifiers().stream()
                    .map(m -> new OrderResponse.Modifier(m.getId(), i.getId(), m.getModifierId(),
                            money(m.getExtraPrice()),
                            new ModifierResponse(m.getModifierId(), productId, m.getModifierName(),
                                    money(m.getExtraPrice()))))
                    .toList();
            return new OrderResponse.Item(i.getId(), o.getId(), productId, i.getProductSizeId(),
                    i.getQuantity(), money(i.getUnitPrice()), money(i.getTotalPrice()),
                    products.toFlatResponse(i.getProduct()).withName(i.getProductName()), size, modifiers);
        }).toList();
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
