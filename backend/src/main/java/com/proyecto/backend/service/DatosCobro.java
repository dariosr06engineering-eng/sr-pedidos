package com.proyecto.backend.service;

import com.proyecto.backend.model.ProductoNoIncluido.Motivo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Contenido de un pedido mientras se paga. Como en la base de datos solo se guardan pedidos
 * pagados, hasta entonces viaja en los metadatos del cobro de la pasarela y vuelve intacto
 * cuando el cliente paga.
 *
 * Formato (texto, porque los metadatos son pares clave/valor de hasta 500 caracteres):
 *   lineas     "10x2x900;61x1x200"   productoId x cantidad x precio en céntimos (el autorizado)
 *   excluidos  "31:SOLO_NOCHE;999:AGOTADO"   lo que ya no se podía pedir al empezar a pagar
 * Si un valor no cabe en 500 caracteres se reparte en varias claves: lineas, lineas_2, lineas_3…
 */
final class DatosCobro {

    static final int MAX_VALOR = 500;
    private static final String VERSION = "1";

    record Linea(int productoId, int cantidad, long precioCentimos) {
        long subtotal() { return precioCentimos * cantidad; }
    }

    record Excluido(int productoId, Motivo motivo) { }

    record Datos(String nombre, String email, String telefono, List<Linea> lineas, List<Excluido> excluidos) {
        long totalCentimos() { return lineas.stream().mapToLong(Linea::subtotal).sum(); }
    }

    private DatosCobro() { }

    static Map<String, String> aMetadatos(Datos d) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("version", VERSION);
        m.put("nombre", d.nombre());
        m.put("email", d.email());
        if (d.telefono() != null) m.put("telefono", d.telefono());
        repartir(m, "lineas", d.lineas().stream()
                .map(l -> l.productoId() + "x" + l.cantidad() + "x" + l.precioCentimos()).toList());
        repartir(m, "excluidos", d.excluidos().stream()
                .map(e -> e.productoId() + ":" + e.motivo().name()).toList());
        return m;
    }

    /** @throws IllegalArgumentException si los metadatos no tienen el formato esperado */
    static Datos deMetadatos(Map<String, String> m) {
        if (!VERSION.equals(m.get("version"))) {
            throw new IllegalArgumentException("Metadatos de cobro sin versión conocida: no es un cobro de esta web.");
        }
        List<Linea> lineas = new ArrayList<>();
        for (String t : juntar(m, "lineas")) {
            String[] p = t.split("x");
            if (p.length != 3) throw new IllegalArgumentException("Línea de cobro mal formada: " + t);
            lineas.add(new Linea(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Long.parseLong(p[2])));
        }
        List<Excluido> excluidos = new ArrayList<>();
        for (String t : juntar(m, "excluidos")) {
            String[] p = t.split(":");
            if (p.length != 2) throw new IllegalArgumentException("Producto excluido mal formado: " + t);
            excluidos.add(new Excluido(Integer.parseInt(p[0]), Motivo.valueOf(p[1])));
        }
        if (lineas.isEmpty()) throw new IllegalArgumentException("Cobro sin líneas.");
        return new Datos(m.get("nombre"), m.get("email"), m.get("telefono"), lineas, excluidos);
    }

    /** Productos cobrados, para apuntarlos en el pago: "10;61". */
    static String aIncluidos(Set<Integer> ids) {
        return ids.stream().map(String::valueOf).collect(Collectors.joining(";"));
    }

    static Set<Integer> deIncluidos(String texto) {
        Set<Integer> ids = new LinkedHashSet<>();
        if (texto == null || texto.isBlank()) return ids;
        for (String t : texto.split(";")) ids.add(Integer.parseInt(t.trim()));
        return ids;
    }

    private static void repartir(Map<String, String> m, String clave, List<String> elementos) {
        StringBuilder actual = new StringBuilder();
        int parte = 1;
        for (String e : elementos) {
            if (actual.length() > 0 && actual.length() + 1 + e.length() > MAX_VALOR) {
                m.put(nombreParte(clave, parte++), actual.toString());
                actual.setLength(0);
            }
            if (actual.length() > 0) actual.append(';');
            actual.append(e);
        }
        if (actual.length() > 0) m.put(nombreParte(clave, parte), actual.toString());
    }

    private static List<String> juntar(Map<String, String> m, String clave) {
        List<String> elementos = new ArrayList<>();
        for (int parte = 1; m.containsKey(nombreParte(clave, parte)); parte++) {
            for (String e : m.get(nombreParte(clave, parte)).split(";")) {
                if (!e.isBlank()) elementos.add(e.trim());
            }
        }
        return elementos;
    }

    private static String nombreParte(String clave, int parte) {
        return parte == 1 ? clave : clave + "_" + parte;
    }
}
