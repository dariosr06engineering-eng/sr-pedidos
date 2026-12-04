package com.proyecto.backend.web;

import com.jayway.jsonpath.JsonPath;
import com.proyecto.backend.support.ApiTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** La web y el panel muestran los productos de cada sección por orden alfabético. */
@DisplayName("Productos por orden alfabético en la web y en el panel")
class OrdenProductosApiTest extends ApiTestBase {

    private List<String> nombresDeLaSeccion(String json, String seccion) {
        return JsonPath.read(json, "$.categorias[?(@.nombre == '" + seccion + "')].productos[*].nombre");
    }

    @Test
    @DisplayName("carta (web y «Nuevo pedido»): alfabético dentro de cada sección")
    void carta() throws Exception {
        String json = pedirCarta().andReturn().getResponse().getContentAsString();

        assertThat(nombresDeLaSeccion(json, "Sección 3")).containsExactly(
                "Producto 20", "Producto 21", "Producto 22", "Producto 23",
                "Producto 24", "Producto 25", "Producto 26");
        assertThat(nombresDeLaSeccion(json, "Sección 2")).containsExactly("Producto 10", "Producto 11");
        assertThat(nombresDeLaSeccion(json, "Sección 4")).containsExactly("Producto 60", "Producto 61", "Producto 62");
        // Las secciones mantienen su orden
        List<String> secciones = JsonPath.read(json, "$.categorias[*].nombre");
        assertThat(secciones).containsExactly("Sección 1", "Sección 2", "Sección 3", "Sección 4", "Productos de mañana", "Productos de tarde", "Productos de finde noche");
    }

    @Test
    @DisplayName("panel (Productos): por sección y, dentro de cada una, alfabético")
    void panel() throws Exception {
        String json = mvc.perform(get("/api/panel/productos").session(iniciarSesion()))
                .andReturn().getResponse().getContentAsString();

        List<String> seccion3 = JsonPath.read(json, "$[?(@.categoria == 'Sección 3')].nombre");
        assertThat(seccion3).containsExactly(
                "Producto 20", "Producto 21", "Producto 22", "Producto 23",
                "Producto 24", "Producto 25", "Producto 26");
        List<String> secciones = JsonPath.read(json, "$[*].categoria");
        assertThat(secciones.stream().distinct().toList())
                .containsExactly("Sección 1", "Sección 2", "Sección 3", "Sección 4", "Productos de mañana", "Productos de tarde", "Productos de finde noche");
    }
}
