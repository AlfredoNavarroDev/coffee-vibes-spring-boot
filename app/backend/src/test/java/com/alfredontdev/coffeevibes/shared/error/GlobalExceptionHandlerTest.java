package com.alfredontdev.coffeevibes.shared.error;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.lang.reflect.Method;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.method.MethodValidationResult;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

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

        @GetMapping("/missing")
        void missing() throws NoResourceFoundException {
            throw new NoResourceFoundException(HttpMethod.GET, "missing", "missing");
        }

        @GetMapping("/only-get")
        void onlyGet() {}

        @GetMapping("/hmv")
        void hmv(int n) throws NoSuchMethodException {
            Method m = Probe.class.getDeclaredMethod("hmv", int.class);
            var param = new ParameterValidationResult(new MethodParameter(m, 0), n,
                    List.of(new DefaultMessageSourceResolvable("debe ser positivo")), null, null, null, (r, c) -> null);
            throw new HandlerMethodValidationException(MethodValidationResult.create(this, m, List.of(param)));
        }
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
    void unknownRouteIs404NotFound() throws Exception {
        mvc.perform(get("/missing"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.error.code").value("NOT_FOUND"))
            .andExpect(jsonPath("$.error.details").doesNotExist());
    }

    @Test
    void wrongHttpMethodIs405() throws Exception {
        mvc.perform(post("/only-get"))
            .andExpect(status().isMethodNotAllowed())
            .andExpect(jsonPath("$.error.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void methodValidationFailureIs400ValidationError() throws Exception {
        mvc.perform(get("/hmv").param("n", "0"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
            .andExpect(jsonPath("$.error.message").value("Datos inválidos"));
    }

    @Test
    void malformedJsonIs400BadRequest() throws Exception {
        mvc.perform(post("/val").contentType(MediaType.APPLICATION_JSON).content("{"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error.code").value("BAD_REQUEST"))
            .andExpect(jsonPath("$.error.message").value("Cuerpo de la petición inválido"));
    }

    @Test
    void unexpectedErrorIs500WithoutLeakingMessage() throws Exception {
        mvc.perform(get("/boom"))
            .andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.error.code").value("INTERNAL_ERROR"))
            .andExpect(jsonPath("$.error.message").value("Error interno del servidor"));
    }
}
