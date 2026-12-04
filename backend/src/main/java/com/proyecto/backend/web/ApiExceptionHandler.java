package com.proyecto.backend.web;

import com.proyecto.backend.pago.AvisoNoValidoException;
import com.proyecto.backend.pago.ClaveYaUsadaException;
import com.proyecto.backend.pago.PasarelaException;
import com.proyecto.backend.pago.SesionPagoNoEncontradaException;
import com.proyecto.backend.config.LimiteTamanoFilter;
import com.proyecto.backend.service.NoEncontradoException;
import com.proyecto.backend.service.PedidoInvalidoException;
import com.proyecto.backend.service.ServicioNoDisponibleException;
import com.proyecto.backend.service.YaEntregadoException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Map;
import java.util.stream.Collectors;

/** Traduce los errores a respuestas JSON (RFC 7807) con mensajes en español. */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final String CABECERA_CLAVE = "Idempotency-Key";

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail validacion(MethodArgumentNotValidException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Hay datos que no son válidos.");
        Map<String, String> campos = ex.getBindingResult().getFieldErrors().stream()
                .collect(Collectors.toMap(f -> f.getField().replaceAll("\\[\\d+\\].*$", ""), f -> String.valueOf(f.getDefaultMessage()), (a, b) -> a));
        pd.setProperty("campos", campos);
        return pd;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail jsonInvalido(HttpMessageNotReadableException ex) {
        for (Throwable c = ex; c != null; c = c.getCause()) {
            if (c instanceof LimiteTamanoFilter.CuerpoDemasiadoGrande) {
                return ProblemDetail.forStatusAndDetail(HttpStatus.PAYLOAD_TOO_LARGE, "La petición es demasiado grande.");
            }
        }
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "El cuerpo de la petición no es un JSON válido.");
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ProblemDetail faltaCabecera(MissingRequestHeaderException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Falta la cabecera " + ex.getHeaderName() + ".");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail parametroInvalido(MethodArgumentTypeMismatchException ex) {
        String detalle = CABECERA_CLAVE.equals(ex.getName())
                ? "La cabecera Idempotency-Key no es un UUID válido."
                : "El parámetro «" + ex.getName() + "» no es válido.";
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detalle);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ProblemDetail credenciales(AuthenticationException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "Usuario o contraseña incorrectos.");
    }

    /** Acción del panel reservada al administrador (p. ej. el semi-administrador apagando el servicio). */
    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail sinPermiso(AccessDeniedException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, ex.getMessage());
    }

    @ExceptionHandler(NoEncontradoException.class)
    public ProblemDetail noEncontrado(NoEncontradoException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(YaEntregadoException.class)
    public ProblemDetail yaEntregado(YaEntregadoException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(PedidoInvalidoException.class)
    public ProblemDetail pedidoInvalido(PedidoInvalidoException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage());
    }

    @ExceptionHandler(PasarelaException.class)
    public ProblemDetail pasarela(PasarelaException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY, ex.getMessage());
    }

    @ExceptionHandler(ClaveYaUsadaException.class)
    public ProblemDetail claveYaUsada(ClaveYaUsadaException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(SesionPagoNoEncontradaException.class)
    public ProblemDetail pagoNoEncontrado(SesionPagoNoEncontradaException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(AvisoNoValidoException.class)
    public ProblemDetail avisoNoValido(AvisoNoValidoException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(ServicioNoDisponibleException.class)
    public ProblemDetail servicioNoDisponible(ServicioNoDisponibleException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage());
    }
}
