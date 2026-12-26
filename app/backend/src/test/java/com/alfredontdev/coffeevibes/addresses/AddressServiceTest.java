package com.alfredontdev.coffeevibes.addresses;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.addresses.dto.AddressResponse;
import com.alfredontdev.coffeevibes.addresses.dto.CreateAddressRequest;
import com.alfredontdev.coffeevibes.addresses.dto.UpdateAddressRequest;
import com.alfredontdev.coffeevibes.addresses.entity.Address;
import com.alfredontdev.coffeevibes.addresses.repository.AddressRepository;
import com.alfredontdev.coffeevibes.addresses.service.AddressService;
import com.alfredontdev.coffeevibes.shared.error.ForbiddenException;
import com.alfredontdev.coffeevibes.shared.error.NotFoundException;
import com.alfredontdev.coffeevibes.users.repository.UserRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AddressServiceTest {

    private static final int OWNER = 1;
    private static final int STRANGER = 2;

    @Mock AddressRepository addresses;
    @Mock UserRepository users;
    @InjectMocks AddressService service;

    private static Address address(boolean isDefault) {
        Address a = new Address(OWNER, "Calle", "Lima", "Piso 3", isDefault);
        a.setId(10);
        return a;
    }

    private void saveReturnsArgument() {
        when(addresses.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void listMapsEveryAddress() {
        when(addresses.findByUserIdOrderByIdDesc(OWNER)).thenReturn(List.of(address(true)));

        assertThat(service.list(OWNER))
                .containsExactly(new AddressResponse(10, OWNER, "Calle", "Lima", "Piso 3", true));
    }

    @Test
    void missingAddressIsNotFound() {
        when(addresses.findById(10)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(10, OWNER))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Direccion no encontrada");
    }

    @Test
    void someoneElsesAddressIsForbiddenForEveryAction() {
        when(addresses.findById(10)).thenReturn(Optional.of(address(false)));
        UpdateAddressRequest change = new UpdateAddressRequest("Otra", null, null, true);

        assertThatThrownBy(() -> service.get(10, STRANGER))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("No tienes permiso para acceder a esta direccion");
        assertThatThrownBy(() -> service.update(10, STRANGER, change))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("No tienes permiso para modificar esta direccion");
        assertThatThrownBy(() -> service.delete(10, STRANGER))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("No tienes permiso para eliminar esta direccion");
        verify(addresses, never()).unsetDefault(anyInt(), anyInt());
        verify(addresses, never()).delete(any());
    }

    @Test
    void createDefaultsToNotDefaultAndBlankReferenceToNull() {
        saveReturnsArgument();

        AddressResponse created = service.create(OWNER, new CreateAddressRequest("Calle", "Lima", "", null));

        assertThat(created.isDefault()).isFalse();
        assertThat(created.reference()).isNull();
        assertThat(created.userId()).isEqualTo(OWNER);
        verify(users).lockById(OWNER);
        verify(addresses, never()).unsetDefault(anyInt(), anyInt());
    }

    @Test
    void createAsDefaultLocksThenUnsetsThenInserts() {
        saveReturnsArgument();

        AddressResponse created = service.create(OWNER, new CreateAddressRequest("Calle", "Lima", null, true));

        assertThat(created.isDefault()).isTrue();
        InOrder order = inOrder(users, addresses);
        order.verify(users).lockById(OWNER);
        order.verify(addresses).unsetDefault(OWNER, 0);
        order.verify(addresses).save(any());
    }

    @Test
    void updateLocksBeforeLoadingAndKeepsAbsentFields() {
        Address stored = address(false);
        when(addresses.findById(10)).thenReturn(Optional.of(stored));

        AddressResponse updated = service.update(10, OWNER, new UpdateAddressRequest("Nueva", null, null, true));

        assertThat(updated).isEqualTo(new AddressResponse(10, OWNER, "Nueva", "Lima", "Piso 3", true));
        InOrder order = inOrder(users, addresses);
        order.verify(users).lockById(OWNER);
        order.verify(addresses).findById(10);
        order.verify(addresses).unsetDefault(OWNER, 10);
    }

    @Test
    void updateCanClearReferenceAndRemoveTheDefaultFlag() {
        when(addresses.findById(10)).thenReturn(Optional.of(address(true)));

        AddressResponse updated = service.update(10, OWNER, new UpdateAddressRequest(null, null, "", false));

        assertThat(updated.reference()).isEmpty();
        assertThat(updated.isDefault()).isFalse();
        verify(addresses, never()).unsetDefault(anyInt(), anyInt());
    }

    @Test
    void deleteLocksThenRemoves() {
        Address stored = address(true);
        when(addresses.findById(10)).thenReturn(Optional.of(stored));

        service.delete(10, OWNER);

        InOrder order = inOrder(users, addresses);
        order.verify(users).lockById(OWNER);
        order.verify(addresses).findById(10);
        order.verify(addresses).delete(stored);
    }
}
