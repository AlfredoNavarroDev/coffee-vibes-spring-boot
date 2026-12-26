package com.alfredontdev.coffeevibes.addresses.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** "createdAt" is not mapped: the API never exposes it and the column has a database default. */
@Entity
@Getter
@Setter
@NoArgsConstructor
public class Address {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, updatable = false)
    private Integer userId;

    @Column(nullable = false)
    private String street;

    @Column(nullable = false)
    private String city;

    private String reference;

    @Column(name = "isDefault", nullable = false)
    private boolean isDefault;

    public Address(Integer userId, String street, String city, String reference, boolean isDefault) {
        this.userId = userId;
        this.street = street;
        this.city = city;
        this.reference = reference;
        this.isDefault = isDefault;
    }
}
