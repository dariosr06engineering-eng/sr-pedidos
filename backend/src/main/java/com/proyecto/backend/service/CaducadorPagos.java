package com.proyecto.backend.service;

import com.proyecto.backend.pago.PasarelaPago;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Cierra los cobros que no se han pagado a tiempo (tiempo límite de pago, por defecto 5 minutos):
 * al crear un cobro se programa su cierre en la pasarela. Si el cliente intenta pagar después, la
 * pasarela le dice que el pago ha caducado y no se le cobra nada.
 *
 * Los cierres programados viven en memoria: si el servidor se reinicia, se pierden. Por eso la
 * pasarela tiene además su propia caducidad (Stripe: mínimo 30 minutos) y, con tarjeta, el pago
 * hecho fuera de tiempo no se cobra (lo comprueba PedidoService al confirmar).
 */
@Component
public class CaducadorPagos implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(CaducadorPagos.class);

    private final PasarelaPago pasarela;
    private final ScheduledExecutorService hilo = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "caducar-pagos");
        t.setDaemon(true);
        return t;
    });

    public CaducadorPagos(PasarelaPago pasarela) {
        this.pasarela = pasarela;
    }

    /** Cierra el cobro en la pasarela pasado {@code espera} (si para entonces sigue sin pagar). */
    public void programar(String sesionId, Duration espera) {
        hilo.schedule(() -> {
            try {
                pasarela.caducar(sesionId);
            } catch (RuntimeException e) {
                log.warn("No se ha podido cerrar el cobro {} al acabar su tiempo: {}", sesionId, e.getMessage());
            }
        }, Math.max(0, espera.toMillis()), TimeUnit.MILLISECONDS);
    }

    @Override
    public void destroy() {
        hilo.shutdownNow();
    }
}
