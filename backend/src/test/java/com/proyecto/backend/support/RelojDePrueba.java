package com.proyecto.backend.support;

import java.time.*;

/** Reloj que los tests pueden mover a la hora que quieran (hora de Madrid). */
public class RelojDePrueba extends Clock {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private Instant instante = Instant.now();

    public void ponerHoraMadrid(String fechaHora) {
        this.instante = LocalDateTime.parse(fechaHora).atZone(MADRID).toInstant();
    }

    @Override public ZoneId getZone() { return ZoneOffset.UTC; }
    @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instante, zone); }
    @Override public Instant instant() { return instante; }
}
