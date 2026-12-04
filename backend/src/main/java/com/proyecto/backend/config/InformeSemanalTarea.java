package com.proyecto.backend.config;

import com.proyecto.backend.service.InformeSemanalService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Lanza el informe semanal cada lunes (por defecto a las 04:00, hora de España, cuando la
 * jornada del domingo ya ha terminado) y también al arrancar, por si el servidor estaba
 * apagado el lunes. Se desactiva con INFORME_SEMANAL_ACTIVO=false.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.informe.activo", havingValue = "true", matchIfMissing = true)
public class InformeSemanalTarea {

    private static final Logger log = LoggerFactory.getLogger(InformeSemanalTarea.class);

    private final InformeSemanalService informe;

    public InformeSemanalTarea(InformeSemanalService informe) {
        this.informe = informe;
    }

    @Scheduled(cron = "${app.informe.cron:0 0 4 * * MON}", zone = "${app.horario.zona:Europe/Madrid}")
    public void cadaLunes() {
        ejecutar();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void alArrancar() {
        ejecutar();
    }

    private void ejecutar() {
        try {
            informe.generarYVaciar();
        } catch (Exception e) {
            // No se borra nada si el archivo no se pudo guardar; se reintentará en el siguiente arranque o lunes
            log.error("No se ha podido generar el informe semanal. No se ha borrado ningún pedido.", e);
        }
    }
}
