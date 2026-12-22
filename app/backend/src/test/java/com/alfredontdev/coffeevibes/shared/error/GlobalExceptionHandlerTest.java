package com.alfredontdev.coffeevibes.shared.error;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerTest {

    record Body(@NotBlank(message = "El nombre es requerido") String name) {}

    @RestController
    static class Probe {
        @GetMapping("/app")
        void app() { throw new AppException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No existe"); }

        @GetMapping("/boom")
        void boom() { throw new IllegalStateException("secreto interno"); }

        @PostMapping("/val")
        void val(@Valid @RequestBody Body b) {}
    }

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new Probe())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void appExceptionUsesItsStatusAndCode() throws Exception {
        mvc.perform(get("/app"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error.code").value("NOT_FOUND"))
            .andExpect(jsonPath("$.error.message").value("No existe"))
            .andExpect(jsonPath("$.error.details").doesNotExist());
    }

    @Test
    void validationFailureIs400WithFieldDetails() throws Exception {
        mvc.perform(post("/val").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.error.message").value("Datos inválidos"))
            .andExpect(jsonPath("$.error.details[0].field").value("name"))
            .andExpect(jsonPath("$.error.details[0].message").value("El nombre es requerido"));
    }

    @Test
    void unexpectedErrorIs500WithoutLeakingMessage() throws Exception {
        mvc.perform(get("/boom"))
            .andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.error.code").value("INTERNAL_ERROR"))
            .andExpect(jsonPath("$.error.message").value("Error interno del servidor"));
    }
}
