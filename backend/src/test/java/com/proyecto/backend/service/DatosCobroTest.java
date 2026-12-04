package com.proyecto.backend.service;

import com.proyecto.backend.model.ProductoNoIncluido.Motivo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Datos del pedido en los metadatos del cobro")
class DatosCobroTest {

    @Test
    @DisplayName("ida y vuelta: el pedido sale de la pasarela igual que entró")
    void idaYVuelta() {
        var datos = new DatosCobro.Datos("María Peña", "maria@ejemplo.com", "600 000 000",
                List.of(new DatosCobro.Linea(10, 2, 900), new DatosCobro.Linea(61, 1, 200)),
                List.of(new DatosCobro.Excluido(31, Motivo.SOLO_NOCHE), new DatosCobro.Excluido(999, Motivo.AGOTADO)));

        var vuelta = DatosCobro.deMetadatos(DatosCobro.aMetadatos(datos));

        assertThat(vuelta).isEqualTo(datos);
        assertThat(vuelta.totalCentimos()).isEqualTo(2000);
    }

    @Test
    @DisplayName("sin teléfono ni excluidos también funciona")
    void minimo() {
        var datos = new DatosCobro.Datos("Ana", "ana@ejemplo.com", null, List.of(new DatosCobro.Linea(2, 1, 1400)), List.of());
        assertThat(DatosCobro.deMetadatos(DatosCobro.aMetadatos(datos))).isEqualTo(datos);
    }

    @Test
    @DisplayName("si no cabe en 500 caracteres se reparte en varias claves, todas dentro del límite de la pasarela")
    void repartoEnVariasClaves() {
        List<DatosCobro.Linea> lineas = new ArrayList<>();
        List<DatosCobro.Excluido> excluidos = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            lineas.add(new DatosCobro.Linea(1_000_000 + i, 99, 123_456));
            excluidos.add(new DatosCobro.Excluido(2_000_000_000 - i, Motivo.FALTA_INGREDIENTE));
        }
        var datos = new DatosCobro.Datos("a".repeat(100), "b".repeat(140) + "@ejemplo.com", "6".repeat(20), lineas, excluidos);

        Map<String, String> m = DatosCobro.aMetadatos(datos);

        assertThat(m.size()).isLessThanOrEqualTo(50);
        assertThat(m.keySet()).allSatisfy(k -> assertThat(k.length()).isLessThanOrEqualTo(40));
        assertThat(m.values()).allSatisfy(v -> assertThat(v.length()).isLessThanOrEqualTo(DatosCobro.MAX_VALOR));
        assertThat(m).containsKeys("lineas_2", "excluidos_2");
        assertThat(DatosCobro.deMetadatos(m)).isEqualTo(datos);
    }

    @Test
    @DisplayName("un cobro que no es de esta web (sin versión o mal formado) se rechaza")
    void ajeno() {
        assertThatThrownBy(() -> DatosCobro.deMetadatos(Map.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DatosCobro.deMetadatos(Map.of("version", "1", "lineas", "10x2")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DatosCobro.deMetadatos(Map.of("version", "1"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("lista de productos cobrados")
    void incluidos() {
        assertThat(DatosCobro.aIncluidos(Set.of(10))).isEqualTo("10");
        assertThat(DatosCobro.deIncluidos("10;61")).containsExactly(10, 61);
        assertThat(DatosCobro.deIncluidos(null)).isEmpty();
    }
}
