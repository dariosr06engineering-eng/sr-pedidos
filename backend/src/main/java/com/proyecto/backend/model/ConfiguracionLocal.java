package com.proyecto.backend.model;

import jakarta.persistence.*;
import org.hibernate.annotations.DynamicUpdate;

import java.time.OffsetDateTime;

/** Ajustes del servicio online que controla el personal desde el panel (una sola fila, id = 1). */
@Entity
@Table(name = "configuracion_local")
// Al guardar solo se escriben las columnas que han cambiado: si una tablet cambia el tiempo de
// espera mientras otra desactiva los pedidos, ninguno de los dos cambios pisa al otro.
@DynamicUpdate
public class ConfiguracionLocal {

    public static final int ID = 1;
    public static final int ESPERA_MIN = 5;
    public static final int ESPERA_MAX = 240;

    @Id
    private Integer id = ID;

    /** false = la web no acepta pedidos online (la carta se sigue viendo). */
    @Column(name = "pedidos_online_activos", nullable = false)
    private boolean pedidosOnlineActivos = true;

    /** Tiempo medio de preparación que se le indica al cliente, en minutos. */
    @Column(name = "tiempo_espera_min", nullable = false)
    private int tiempoEsperaMin = 45;

    @Column(name = "actualizado_en")
    private OffsetDateTime actualizadoEn;

    public Integer getId() { return id; }
    public boolean isPedidosOnlineActivos() { return pedidosOnlineActivos; }
    public void setPedidosOnlineActivos(boolean v) { this.pedidosOnlineActivos = v; }
    public int getTiempoEsperaMin() { return tiempoEsperaMin; }
    public void setTiempoEsperaMin(int v) { this.tiempoEsperaMin = v; }
    public OffsetDateTime getActualizadoEn() { return actualizadoEn; }
    public void setActualizadoEn(OffsetDateTime v) { this.actualizadoEn = v; }
}
