package com.proyecto.backend.config;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import java.io.IOException;

/** Respuestas de error (RFC 7807) escritas directamente desde los filtros. */
final class Respuestas {

    private Respuestas() { }

    static void problema(HttpServletResponse res, HttpStatus estado, String detalle) throws IOException {
        res.setStatus(estado.value());
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        res.getWriter().write("{\"status\":" + estado.value() + ",\"title\":\"" + estado.getReasonPhrase()
                + "\",\"detail\":\"" + detalle.replace("\\", "\\\\").replace("\"", "\\\"") + "\"}");
    }
}
