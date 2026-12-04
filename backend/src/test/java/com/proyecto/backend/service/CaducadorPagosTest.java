package com.proyecto.backend.service;

import com.proyecto.backend.pago.PasarelaPago.LineaCobro;
import com.proyecto.backend.pago.PasarelaPago.NuevoCobro;
import com.proyecto.backend.support.PasarelaDePrueba;
import com.proyecto.backend.support.RelojDePrueba;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Tiempo límite: cierre programado de los cobros")
class CaducadorPagosTest {

    @Test
    @DisplayName("pasado el tiempo, el cobro sin pagar se cierra en la pasarela")
    void cierraAlAcabarElTiempo() throws Exception {
        PasarelaDePrueba pasarela = new PasarelaDePrueba(new RelojDePrueba());
        String sesion = pasarela.crearSesion(new NuevoCobro(List.of(new LineaCobro("Producto 62", 100, 1)), "x@ejemplo.com",
                "Pedido", Map.of(), "http://x/ok", "http://x/no", Instant.now().plusSeconds(1800)), "clave").id();
        CaducadorPagos caducador = new CaducadorPagos(pasarela);
        try {
            caducador.programar(sesion, Duration.ofMillis(50));
            for (int i = 0; i < 100 && !pasarela.caducadoPorTiempo(sesion); i++) Thread.sleep(20);
            assertThat(pasarela.caducadoPorTiempo(sesion)).isTrue();
        } finally {
            caducador.destroy();
        }
    }

    @Test
    @DisplayName("la caducidad de respaldo en la pasarela es de al menos 30 minutos y redondeada al minuto")
    void caducidadDeRespaldo() {
        Instant ahora = Instant.parse("2026-11-06T12:00:20Z");
        assertThat(PedidoService.caducidadEnLaPasarela(ahora, ahora.plusSeconds(300)))
                .isEqualTo(Instant.parse("2026-11-06T12:31:00Z"));
        // Con un tiempo largo (p. ej. 60 min) manda el tiempo + margen
        assertThat(PedidoService.caducidadEnLaPasarela(ahora, ahora.plusSeconds(3600)))
                .isEqualTo(Instant.parse("2026-11-06T13:02:00Z"));
        // Misma petición repetida en el mismo minuto → mismo valor (idempotencia con la pasarela)
        assertThat(PedidoService.caducidadEnLaPasarela(ahora.plusSeconds(30), ahora.plusSeconds(330)))
                .isEqualTo(PedidoService.caducidadEnLaPasarela(ahora, ahora.plusSeconds(300)));
    }
}
