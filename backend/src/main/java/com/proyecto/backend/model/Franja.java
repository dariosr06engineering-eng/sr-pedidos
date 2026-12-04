package com.proyecto.backend.model;

/**
 * Franja horaria en la que se venden los productos de una sección (ver HorarioService).
 * Una sección sin franja se vende a cualquier hora.
 */
public enum Franja {
    /** Por defecto, todos los días de 08:00 a 14:00 (HORARIO_MANANA_DESDE / HASTA). */
    MANANA,
    /** Por defecto, todos los días de 16:00 a 20:00 (HORARIO_TARDE_DESDE / HASTA). */
    TARDE,
    /** Columna categorias.solo_noche: por defecto, viernes a domingo de 20:00 a 03:00 (HORARIO_NOCHE_*). */
    NOCHE
}
