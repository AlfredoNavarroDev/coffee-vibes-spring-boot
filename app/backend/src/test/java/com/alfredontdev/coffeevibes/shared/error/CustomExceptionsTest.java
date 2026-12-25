package com.alfredontdev.coffeevibes.shared.error;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class CustomExceptionsTest {

    @Test
    void notFoundIs404WithNotFoundCode() {
        NotFoundException e = new NotFoundException("Producto no encontrado");
        assertThat(e).isInstanceOf(AppException.class);
        assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(e.code()).isEqualTo("NOT_FOUND");
        assertThat(e.getMessage()).isEqualTo("Producto no encontrado");
    }

    @Test
    void conflictIs409WithConflictCode() {
        ConflictException e = new ConflictException("La categoría ya existe");
        assertThat(e).isInstanceOf(AppException.class);
        assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(e.code()).isEqualTo("CONFLICT");
        assertThat(e.getMessage()).isEqualTo("La categoría ya existe");
    }
}
