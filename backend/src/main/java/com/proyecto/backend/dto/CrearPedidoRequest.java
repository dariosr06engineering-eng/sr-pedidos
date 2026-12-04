package com.proyecto.backend.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.util.List;

/**
 * Datos que envía el frontend al pagar. NO incluye datos de tarjeta ni precios:
 * los importes se calculan siempre en el servidor con los precios de la base de datos.
 */
public record CrearPedidoRequest(

        @NotBlank @Size(max = 100)
        @Pattern(regexp = SIN_CONTROL, message = MENSAJE_SIN_CONTROL)
        String nombre,

        @NotBlank @Email @Size(max = 150)
        @Pattern(regexp = SIN_CONTROL, message = MENSAJE_SIN_CONTROL)
        String email,

        @Size(max = 20)
        @Pattern(regexp = "^[0-9 +()-]*$", message = "solo puede contener dígitos, espacios y + ( ) -")
        String telefono,

        @NotEmpty @Size(max = 50)
        List<@NotNull(message = "no puede haber líneas vacías") @Valid Linea> lineas
) {
    /**
     * Sin caracteres de control ni invisibles: el nombre se imprimirá en el ticket del local
     * (ESC/POS) y se ve en el panel. Bloquea:
     *  - Cc: controles ASCII y Unicode (saltos de línea, ESC, U+0080–U+009F…);
     *  - Cf: caracteres de formato invisibles (U+202E, que da la vuelta al texto; espacios de ancho cero…);
     *  - Zl / Zp: separadores de línea y de párrafo Unicode (U+2028, U+2029).
     */
    public static final String SIN_CONTROL = "^[^\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]*$";
    public static final String MENSAJE_SIN_CONTROL = "no puede contener saltos de línea ni caracteres de control o invisibles";

    public record Linea(
            @NotNull Integer productoId,
            @Min(1) @Max(99) int cantidad
    ) { }
}
