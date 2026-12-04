package com.proyecto.backend.config;

import com.proyecto.backend.service.VentasService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Cierre de la jornada para las estadísticas de ventas: cada día a las 03:10 (hora de España, la
 * jornada termina a las 03:00) y al arrancar, por si el servidor estaba apagado. El informe semanal
 * también lo hace antes de borrar los pedidos, así que nunca se pierde un día.
 * Se desactiva con VENTAS_CIERRE_ACTIVO=false (los tests lo llaman a mano).
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.ventas.cierre-activo", havingValue = "true", matchIfMissing = true)
public class VentasTarea {

    private static final Logger log = LoggerFactory.getLogger(VentasTarea.class);

    private final VentasService ventas;

    public VentasTarea(VentasService ventas) {
        this.ventas = ventas;
    }

    @Scheduled(cron = "${app.ventas.cierre-cron:0 10 3 * * *}", zone = "${app.horario.zona:Europe/Madrid}")
    public void cadaNoche() {
        cerrar();
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(0)
    public void alArrancar() {
        cerrar();
    }

    private void cerrar() {
        try {
            ventas.cerrarJornadas();
        } catch (RuntimeException e) {
            log.error("No se han podido guardar las ventas de las jornadas cerradas (se reintentará).", e);
        }
    }
}
