package com.alfredontdev.coffeevibes.shared.security;

import com.alfredontdev.coffeevibes.shared.error.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class SecurityErrorHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

    /** Atributo con el mensaje específico puesto por el filtro JWT. */
    public static final String MESSAGE_ATTR = "auth.error.message";

    private final ObjectMapper mapper;

    public SecurityErrorHandlers(ObjectMapper mapper) { this.mapper = mapper; }

    @Override
    public void commence(HttpServletRequest req, HttpServletResponse res, AuthenticationException ex)
            throws IOException {
        Object msg = req.getAttribute(MESSAGE_ATTR);
        write(res, 401, "UNAUTHORIZED", msg != null ? msg.toString() : "Token no proporcionado");
    }

    @Override
    public void handle(HttpServletRequest req, HttpServletResponse res,
                       org.springframework.security.access.AccessDeniedException ex) throws IOException {
        write(res, 403, "FORBIDDEN", "No tienes permisos para esta acción");
    }

    private void write(HttpServletResponse res, int status, String code, String message) throws IOException {
        res.setStatus(status);
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        mapper.writeValue(res.getOutputStream(), ErrorResponse.of(code, message, null));
    }
}
