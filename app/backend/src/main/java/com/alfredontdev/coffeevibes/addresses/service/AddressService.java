package com.alfredontdev.coffeevibes.addresses.service;

import com.alfredontdev.coffeevibes.addresses.dto.AddressResponse;
import com.alfredontdev.coffeevibes.addresses.dto.CreateAddressRequest;
import com.alfredontdev.coffeevibes.addresses.dto.UpdateAddressRequest;
import com.alfredontdev.coffeevibes.addresses.entity.Address;
import com.alfredontdev.coffeevibes.addresses.repository.AddressRepository;
import com.alfredontdev.coffeevibes.shared.error.ForbiddenException;
import com.alfredontdev.coffeevibes.shared.error.NotFoundException;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every write locks the user row before reading the address: Hibernate updates all columns, so a write
 * based on a stale read could restore an old default flag.
 */
@Service
public class AddressService {

    private final AddressRepository addresses;
    private final UserRepository users;

    public AddressService(AddressRepository addresses, UserRepository users) {
        this.addresses = addresses;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<AddressResponse> list(Integer userId) {
        return addresses.findByUserIdOrderByIdDesc(userId).stream().map(AddressResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public AddressResponse get(Integer id, Integer userId) {
        return AddressResponse.from(owned(id, userId, "acceder a"));
    }

    @Transactional
    public AddressResponse create(Integer userId, CreateAddressRequest request) {
        users.lockById(userId);
        boolean isDefault = Boolean.TRUE.equals(request.isDefault());
        if (isDefault) {
            addresses.unsetDefault(userId, 0);
        }
        String reference = request.reference() == null || request.reference().isEmpty()
                ? null : request.reference();
        return AddressResponse.from(addresses.save(
                new Address(userId, request.street(), request.city(), reference, isDefault)));
    }

    @Transactional
    public AddressResponse update(Integer id, Integer userId, UpdateAddressRequest request) {
        users.lockById(userId);
        Address address = owned(id, userId, "modificar");
        if (Boolean.TRUE.equals(request.isDefault())) {
            addresses.unsetDefault(userId, id);
        }
        if (request.street() != null) address.setStreet(request.street());
        if (request.city() != null) address.setCity(request.city());
        if (request.reference() != null) address.setReference(request.reference());
        if (request.isDefault() != null) address.setDefault(request.isDefault());
        return AddressResponse.from(address);
    }

    @Transactional
    public void delete(Integer id, Integer userId) {
        users.lockById(userId);
        addresses.delete(owned(id, userId, "eliminar"));
    }

    private Address owned(Integer id, Integer userId, String action) {
        Address address = addresses.findById(id)
                .orElseThrow(() -> new NotFoundException("Direccion no encontrada"));
        if (!address.getUserId().equals(userId)) {
            throw new ForbiddenException("No tienes permiso para " + action + " esta direccion");
        }
        return address;
    }
}
