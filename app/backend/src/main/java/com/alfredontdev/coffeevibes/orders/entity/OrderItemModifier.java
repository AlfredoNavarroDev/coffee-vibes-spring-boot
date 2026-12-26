package com.alfredontdev.coffeevibes.orders.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Getter
@Setter
@NoArgsConstructor
public class OrderItemModifier {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "orderItemId", nullable = false)
    private OrderItem orderItem;

    @Column(nullable = false)
    private Integer modifierId;

    @Column(nullable = false)
    private String modifierName;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal extraPrice;

    public OrderItemModifier(Integer modifierId, String modifierName, BigDecimal extraPrice) {
        this.modifierId = modifierId;
        this.modifierName = modifierName;
        this.extraPrice = extraPrice;
    }
}
