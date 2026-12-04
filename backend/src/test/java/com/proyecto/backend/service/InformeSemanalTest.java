package com.proyecto.backend.service;

import com.proyecto.backend.support.ApiTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cada lunes: CSV con los pedidos de la semana (sin datos personales) y vaciado de la base de datos. */
@DisplayName("Informe semanal")
class InformeSemanalTest extends ApiTestBase {

    @Autowired InformeSemanalService informe;

    private static final Path CARPETA = Path.of("target/informes-test");

    @BeforeEach
    void carpetaVacia() throws Exception {
        if (Files.exists(CARPETA)) {
            try (var archivos = Files.list(CARPETA)) {
                for (Path p : archivos.toList()) Files.delete(p);
            }
        }
    }

    /** Semana del lunes 2 al domingo 8 de noviembre de 2026; el informe se hace el lunes 9. */
    private void pedidosDeLaSemana() throws Exception {
        reloj.ponerHoraMadrid("2026-11-02T13:00:00");   // lunes
        enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 1, PRODUCTO_61, 2)).andExpect(status().isOk());   // 18,00
        reloj.ponerHoraMadrid("2026-11-09T00:30:00");   // madrugada del lunes 9: aún es la jornada del domingo
        enviarPedido(nuevaClave(), pedido(PRODUCTO_10, 1)).andExpect(status().isOk());          //  9,00
    }

    @Test
    @DisplayName("guarda el CSV con las ventas y borra esos pedidos, pagos, líneas y tickets")
    void generaYVacia() throws Exception {
        pedidosDeLaSemana();
        reloj.ponerHoraMadrid("2026-11-09T04:00:00");

        Optional<Path> archivo = informe.generarYVaciar();

        assertThat(archivo).isPresent();
        assertThat(archivo.get().getFileName().toString())
                .isEqualTo("INFORME SEMANAL desde 2026-11-02 hasta 2026-11-08.csv");
        String csv = Files.readString(archivo.get(), StandardCharsets.UTF_8);
        assertThat(csv).contains("\"Pedidos\";\"2\"")
                .contains("\"Total vendido (IVA incl.)\";\"27,00 €\"")
                .contains("\"Producto 2\";\"1\";\"14,00 €\"")
                .contains("\"P-000001\";\"02/11/2026\";\"13:00\";\"PAGADO\"");

        assertThat(contar("pedidos")).isZero();
        assertThat(contar("pagos")).isZero();
        assertThat(contar("detalles_pedido")).isZero();
        assertThat(contar("tickets_impresion")).isZero();
    }

    @Test
    @DisplayName("el informe no contiene nombre, email ni teléfono de los clientes")
    void sinDatosPersonales() throws Exception {
        pedidosDeLaSemana();
        reloj.ponerHoraMadrid("2026-11-09T04:00:00");

        String csv = Files.readString(informe.generarYVaciar().orElseThrow(), StandardCharsets.UTF_8);

        assertThat(csv).doesNotContain("Cliente Test").doesNotContain("test@ejemplo.com").doesNotContain("600 000 000");
    }

    @Test
    @DisplayName("los pedidos de la semana en curso no se tocan")
    void respetaLaSemanaActual() throws Exception {
        pedidosDeLaSemana();
        reloj.ponerHoraMadrid("2026-11-09T13:00:00");    // lunes 9 al mediodía: semana nueva
        enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1)).andExpect(status().isOk());

        informe.generarYVaciar();

        assertThat(contar("pedidos")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT numero_pedido FROM pedidos", String.class)).isEqualTo("P-000003");
    }

    @Test
    @DisplayName("la numeración NO se reinicia: tras vaciar, el siguiente pedido sigue la cuenta")
    void numeracionSigue() throws Exception {
        pedidosDeLaSemana();
        reloj.ponerHoraMadrid("2026-11-09T04:00:00");
        informe.generarYVaciar();

        reloj.ponerHoraMadrid("2026-11-09T13:00:00");
        enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1)).andExpect(jsonPath("$.numeroPedido").value("P-000003"));
    }

    @Test
    @DisplayName("sin pedidos que informar no crea ningún archivo")
    void sinPedidos() throws Exception {
        reloj.ponerHoraMadrid("2026-11-09T04:00:00");
        assertThat(informe.generarYVaciar()).isEmpty();
        assertThat(Files.exists(CARPETA) ? Files.list(CARPETA).count() : 0).isZero();
    }

    @Test
    @DisplayName("si falla el borrado de los pedidos, no queda el archivo (no se contarán dos veces)")
    void falloAlVaciar() throws Exception {
        pedidosDeLaSemana();
        reloj.ponerHoraMadrid("2026-11-09T04:00:00");
        // Simula un fallo de la base de datos al borrar los pedidos
        jdbc.execute("CREATE FUNCTION fallo_simulado() RETURNS trigger LANGUAGE plpgsql AS "
                + "$$ BEGIN RAISE EXCEPTION 'fallo simulado'; END $$");
        jdbc.execute("CREATE TRIGGER fallo_simulado BEFORE DELETE ON pedidos "
                + "FOR EACH STATEMENT EXECUTE FUNCTION fallo_simulado()");
        try {
            assertThatThrownBy(() -> informe.generarYVaciar()).isInstanceOf(RuntimeException.class);
        } finally {
            jdbc.execute("DROP TRIGGER fallo_simulado ON pedidos");
            jdbc.execute("DROP FUNCTION fallo_simulado()");
        }

        assertThat(Files.exists(CARPETA) ? Files.list(CARPETA).count() : 0).isZero();
        assertThat(contar("pedidos")).isEqualTo(2);
        assertThat(contar("pagos")).isEqualTo(2);
    }

    @Test
    @DisplayName("si el servidor estuvo apagado varias semanas, el informe las incluye todas")
    void variasSemanas() throws Exception {
        reloj.ponerHoraMadrid("2026-10-20T13:00:00");
        enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1)).andExpect(status().isOk());
        pedidosDeLaSemana();
        reloj.ponerHoraMadrid("2026-11-11T10:00:00");    // miércoles: arranque tardío

        Path archivo = informe.generarYVaciar().orElseThrow();

        assertThat(archivo.getFileName().toString()).isEqualTo("INFORME SEMANAL desde 2026-10-20 hasta 2026-11-08.csv");
        assertThat(contar("pedidos")).isZero();
    }
}
