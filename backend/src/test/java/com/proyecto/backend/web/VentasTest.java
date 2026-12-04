package com.proyecto.backend.web;

import com.proyecto.backend.service.InformeSemanalService;
import com.proyecto.backend.service.VentasService;
import com.proyecto.backend.support.ApiTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Estadísticas de ventas del panel: cierre de jornada, gráfico por días/semanas/meses/años y detalle. */
@DisplayName("Panel: estadísticas de ventas")
class VentasTest extends ApiTestBase {

    @Autowired VentasService ventas;
    @Autowired InformeSemanalService informe;

    private MockHttpSession sesion;

    @BeforeEach
    void entrar() throws Exception {
        sesion = iniciarSesion();
    }

    private void pedidoPanel(String origen, int productoId, int cantidad, String cobro) throws Exception {
        String json = mvc.perform(post("/api/panel/pedidos").session(sesion).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"origen\":\"" + origen + "\",\"nombre\":\"X\",\"lineas\":[{\"productoId\":" + productoId
                                + ",\"cantidad\":" + cantidad + "}]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        if (cobro != null) {
            String numero = com.jayway.jsonpath.JsonPath.read(json, "$.numeroPedido");
            mvc.perform(post("/api/panel/pedidos/" + numero + "/entregar").session(sesion).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"metodoPago\":\"" + cobro + "\"}")).andExpect(status().isOk());
        }
    }

    /** Miércoles 4: web 18 € (Producto 2 + 2 × Producto 61) + madrugada del jueves (aún jornada del miércoles) 1 € + panel sin cobrar.
     *  Jueves 5: panel cobrado en efectivo 9 € (Producto 10). */
    private void ventasDeEjemplo() throws Exception {
        reloj.ponerHoraMadrid("2026-11-04T13:00:00");
        enviarPedido(nuevaClave(), pedido(PRODUCTO_2, 1, PRODUCTO_61, 2)).andExpect(status().isOk());
        pedidoPanel("TELEFONO", PRODUCTO_62, 5, null);                       // nunca se recoge: no es venta
        reloj.ponerHoraMadrid("2026-11-05T00:30:00");
        enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1)).andExpect(status().isOk());
        reloj.ponerHoraMadrid("2026-11-05T13:00:00");
        pedidoPanel("LOCAL", PRODUCTO_10, 1, "EFECTIVO");
    }

    private ResultActions serie(String vista, int atras) throws Exception {
        return mvc.perform(get("/api/panel/ventas").param("vista", vista).param("atras", String.valueOf(atras)).session(sesion));
    }

    @Test
    @DisplayName("al cerrar las jornadas se guarda el total y las unidades de cada producto (solo lo cobrado)")
    void cierreDeJornada() throws Exception {
        ventasDeEjemplo();
        reloj.ponerHoraMadrid("2026-11-06T13:00:00");

        assertThat(ventas.cerrarJornadas()).isEqualTo(2);

        assertThat(jdbc.queryForObject("SELECT total FROM ventas_dia WHERE jornada = '2026-11-04'", BigDecimal.class))
                .isEqualByComparingTo("19.00");
        assertThat(jdbc.queryForObject("SELECT pedidos FROM ventas_dia WHERE jornada = '2026-11-04'", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT unidades FROM ventas_dia_producto WHERE jornada = '2026-11-04' AND producto = 'Producto 61'",
                Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT unidades FROM ventas_dia_producto WHERE jornada = '2026-11-04' AND producto = 'Producto 62'",
                Integer.class)).isEqualTo(1);                          // la del panel sin cobrar no cuenta
        assertThat(jdbc.queryForObject("SELECT total FROM ventas_dia WHERE jornada = '2026-11-05'", BigDecimal.class))
                .isEqualByComparingTo("9.00");
        assertThat(contar("ventas_dia")).isEqualTo(2);

        // Repetirlo no duplica nada
        ventas.cerrarJornadas();
        assertThat(contar("ventas_dia")).isEqualTo(2);
        assertThat(contar("ventas_dia_producto")).isEqualTo(4);
    }

    @Test
    @DisplayName("el informe semanal guarda las ventas antes de borrar los pedidos: el gráfico no pierde nada")
    void informeNoBorraLasVentas() throws Exception {
        ventasDeEjemplo();
        reloj.ponerHoraMadrid("2026-11-09T04:00:00");   // lunes: informe semanal

        informe.generarYVaciar();

        assertThat(contar("pedidos")).isZero();
        assertThat(contar("ventas_dia")).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT SUM(total) FROM ventas_dia", BigDecimal.class)).isEqualByComparingTo("28.00");
    }

    @Test
    @DisplayName("vista diaria: 14 días que acaban hoy («Hoy», «Ayer», «Anteayer»), con lo de hoy al momento")
    void vistaDiaria() throws Exception {
        ventasDeEjemplo();
        reloj.ponerHoraMadrid("2026-11-06T13:00:00");
        ventas.cerrarJornadas();
        enviarPedido(nuevaClave(), pedido(PRODUCTO_10, 1));         // hoy, aún sin cerrar

        serie("DIARIA", 0)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.puntos", hasSize(14)))
                .andExpect(jsonPath("$.puntos[13].etiqueta").value("Hoy"))
                .andExpect(jsonPath("$.puntos[13].total").value(9.00))
                .andExpect(jsonPath("$.puntos[12].etiqueta").value("Ayer"))
                .andExpect(jsonPath("$.puntos[12].total").value(9.00))
                .andExpect(jsonPath("$.puntos[11].etiqueta").value("Anteayer"))
                .andExpect(jsonPath("$.puntos[11].total").value(19.00))
                .andExpect(jsonPath("$.puntos[10].etiqueta").value("mar 3 nov"))
                .andExpect(jsonPath("$.resumen.total").value(37.00))
                .andExpect(jsonPath("$.resumen.mejor").value("Anteayer"))
                .andExpect(jsonPath("$.hayAnteriores").value(false));
    }

    @Test
    @DisplayName("vistas semanal, mensual y anual: cada barra es una semana, un mes o un año")
    void otrasVistas() throws Exception {
        ventasDeEjemplo();
        reloj.ponerHoraMadrid("2026-11-06T13:00:00");
        ventas.cerrarJornadas();

        serie("SEMANAL", 0)
                .andExpect(jsonPath("$.puntos", hasSize(12)))
                .andExpect(jsonPath("$.puntos[11].etiqueta").value("Esta semana"))
                .andExpect(jsonPath("$.puntos[11].desde").value("2026-11-02"))
                .andExpect(jsonPath("$.puntos[11].hasta").value("2026-11-08"))
                .andExpect(jsonPath("$.puntos[11].total").value(28.00))
                .andExpect(jsonPath("$.puntos[10].etiqueta").value("26 oct–1 nov"));
        serie("MENSUAL", 0)
                .andExpect(jsonPath("$.puntos", hasSize(12)))
                .andExpect(jsonPath("$.puntos[11].etiqueta").value("Este mes"))
                .andExpect(jsonPath("$.puntos[11].total").value(28.00))
                .andExpect(jsonPath("$.puntos[10].etiqueta").value("oct 2026"));
        serie("ANUAL", 0)
                .andExpect(jsonPath("$.puntos[-1:].etiqueta", contains("Este año")))
                .andExpect(jsonPath("$.puntos[-1:].total", contains(28.00)));
    }

    @Test
    @DisplayName("ir hacia atrás: la pantalla anterior de la vista diaria acaba 14 días antes")
    void haciaAtras() throws Exception {
        reloj.ponerHoraMadrid("2026-10-01T13:00:00");
        enviarPedido(nuevaClave(), pedido(PRODUCTO_62, 1));
        reloj.ponerHoraMadrid("2026-11-06T13:00:00");
        ventas.cerrarJornadas();

        serie("DIARIA", 0).andExpect(jsonPath("$.hayAnteriores").value(true));
        serie("DIARIA", 1)
                .andExpect(jsonPath("$.puntos[13].desde").value("2026-10-23"))
                .andExpect(jsonPath("$.hayAnteriores").value(true));
        serie("DIARIA", 2)
                .andExpect(jsonPath("$.puntos[?(@.desde == '2026-10-01')].total", contains(1.00)))
                .andExpect(jsonPath("$.hayAnteriores").value(false));
    }

    @Test
    @DisplayName("detalle de un periodo: dinero en bruto y unidades de cada producto (de más a menos)")
    void detalle() throws Exception {
        ventasDeEjemplo();
        reloj.ponerHoraMadrid("2026-11-06T13:00:00");
        ventas.cerrarJornadas();
        enviarPedido(nuevaClave(), pedido(PRODUCTO_61, 3));             // hoy: entra si el periodo incluye hoy

        mvc.perform(get("/api/panel/ventas/detalle").param("desde", "2026-11-02").param("hasta", "2026-11-08").session(sesion))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(34.00))
                .andExpect(jsonPath("$.etiqueta").value("2 nov 2026 – 8 nov 2026"))
                .andExpect(jsonPath("$.productos[0].producto").value("Producto 61"))
                .andExpect(jsonPath("$.productos[0].unidades").value(5))
                .andExpect(jsonPath("$.productos[*].producto", containsInAnyOrder("Producto 61", "Producto 2", "Producto 62", "Producto 10")));

        mvc.perform(get("/api/panel/ventas/detalle").param("desde", "2026-11-04").param("hasta", "2026-11-04").session(sesion))
                .andExpect(jsonPath("$.total").value(19.00))
                .andExpect(jsonPath("$.etiqueta").value("4 nov 2026"));
    }

    @Test
    @DisplayName("sin ventas: todo a cero y sin «mejor periodo»")
    void sinVentas() throws Exception {
        serie("DIARIA", 0)
                .andExpect(jsonPath("$.resumen.total").value(0))
                .andExpect(jsonPath("$.resumen.mejor").doesNotExist());
    }

    @Test
    @DisplayName("solo con sesión del panel; datos no válidos → 400/422")
    void seguridadYValidacion() throws Exception {
        mvc.perform(get("/api/panel/ventas")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/panel/ventas/detalle").param("desde", "2026-11-01").param("hasta", "2026-11-02"))
                .andExpect(status().isUnauthorized());
        serie("SEMANERA", 0).andExpect(status().isBadRequest());
        mvc.perform(get("/api/panel/ventas/detalle").param("desde", "2026-11-05").param("hasta", "2026-11-01").session(sesion))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/panel/ventas/detalle").param("desde", "ayer").param("hasta", "hoy").session(sesion))
                .andExpect(status().isBadRequest());
    }
}
