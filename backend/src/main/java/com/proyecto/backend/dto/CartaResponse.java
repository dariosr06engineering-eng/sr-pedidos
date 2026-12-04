package com.proyecto.backend.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Carta completa con la disponibilidad calculada en este momento.
 * Es la única fuente de la carta para la web (consulta y pedido online).
 */
public record CartaResponse(
        String nocheDesde,
        String nocheHasta,
        String nocheDias,
        String horarioNoche,
        boolean esNoche,
        boolean pedidosOnlineActivos,
        int tiempoEsperaMin,
        /** Minutos que tiene el cliente para pagar en la pasarela. */
        int tiempoPagoMin,
        List<CategoriaDto> categorias,
        List<ExtraDto> extras
) {
    /**
     * @param soloNoche             su franja es la de noche (equivale a franja = "NOCHE")
     * @param abiertaFueraDeHorario sección con franja abierta a mano ahora (no se muestra el aviso de horario)
     * @param franja                MANANA, TARDE, NOCHE o null (a cualquier hora)
     * @param horario               texto de su franja ("todos los días, de 08:00 a 14:00") o null
     * @param enHorario             ahora es su horario (siempre true si no tiene franja)
     */
    public record CategoriaDto(Integer id, String nombre, String emoji, String nota, String detalle,
                               boolean soloNoche, boolean abiertaFueraDeHorario,
                               String franja, String horario, boolean enHorario,
                               List<ProductoDto> productos) { }

    /**
     * @param disponibleAhora   se puede pedir en este momento
     * @param motivoNoDisponible AGOTADO, SOLO_NOCHE, FUERA_DE_HORARIO, FALTA_INGREDIENTE o null
     * @param alergenos          códigos de alérgenos (GLUTEN, HUEVO…)
     * @param alergenosConfirmados false = borrador pendiente de confirmar por el local
     * @param ingredientesAgotados ingredientes que lleva y están agotados (motivo FALTA_INGREDIENTE)
     */
    public record ProductoDto(Integer id, String nombre, String descripcion, List<String> incluye,
                              BigDecimal precioUnitario, String emoji,
                              boolean disponibleAhora, String motivoNoDisponible,
                              List<String> alergenos, boolean alergenosConfirmados,
                              List<String> ingredientesAgotados) { }

    public record ExtraDto(String nombre, BigDecimal precio) { }
}
