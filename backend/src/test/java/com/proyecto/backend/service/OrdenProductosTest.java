package com.proyecto.backend.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Orden alfabético de los productos")
class OrdenProductosTest {

    private static List<String> ordenar(String... nombres) {
        List<String> lista = new ArrayList<>(List.of(nombres));
        lista.sort(OrdenProductos.NOMBRES);
        return lista;
    }

    @Test
    @DisplayName("una fracción al principio se ignora: «½ Producto B» va justo debajo de «Producto B»")
    void fracciones() {
        assertThat(ordenar("½ Producto B", "Producto B grande", "Producto A", "Producto B"))
                .containsExactly("Producto A", "Producto B", "½ Producto B", "Producto B grande");
        assertThat(ordenar("½ Producto D", "Producto D")).containsExactly("Producto D", "½ Producto D");
        assertThat(ordenar("1/2 producto c", "Producto C", "Artículo")).containsExactly("Artículo", "Producto C", "1/2 producto c");
    }

    @Test
    @DisplayName("sin distinguir mayúsculas ni tildes, en español")
    void espanol() {
        assertThat(ordenar("Ñandú", "nube", "Etiqueta", "Él", "zeta", "Árbol"))
                .containsExactly("Árbol", "Él", "Etiqueta", "nube", "Ñandú", "zeta");
    }

    @Test
    @DisplayName("quitar la fracción no toca el resto del nombre")
    void sinFraccion() {
        assertThat(OrdenProductos.sinFraccion("½ Producto B")).isEqualTo("Producto B");
        assertThat(OrdenProductos.sinFraccion("3 / 4 Producto")).isEqualTo("Producto");
        assertThat(OrdenProductos.sinFraccion("Producto 2")).isEqualTo("Producto 2");
        assertThat(OrdenProductos.tieneFraccion("Producto 1/2")).isFalse();   // solo al principio
    }
}
