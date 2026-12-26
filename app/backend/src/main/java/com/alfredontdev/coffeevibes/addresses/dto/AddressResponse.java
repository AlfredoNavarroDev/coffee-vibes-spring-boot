package com.alfredontdev.coffeevibes.addresses.dto;

import com.alfredontdev.coffeevibes.addresses.entity.Address;

public record AddressResponse(
        Integer id, Integer userId, String street, String city, String reference, boolean isDefault) {

    public static AddressResponse from(Address a) {
        return new AddressResponse(
                a.getId(), a.getUserId(), a.getStreet(), a.getCity(), a.getReference(), a.isDefault());
    }
}
