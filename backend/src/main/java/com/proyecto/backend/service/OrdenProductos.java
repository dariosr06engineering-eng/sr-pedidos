package com.proyecto.backend.service;

import com.proyecto.backend.model.Producto;

import java.text.Collator;
import java.util.Comparator;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Orden en el que se muestran los productos (web, carta y panel): alfabético, en español, sin
 * distinguir mayúsculas ni tildes e ignorando una fracción al principio del nombre. Así
 * «½ Producto B» sale justo debajo de «Producto B». Las secciones mantienen su propio orden (columna categorias.orden).
 */
public final class OrdenProductos {

    /** Fracción al principio del nombre: «½ », «¼», «1/2 », «3 / 4 »… */
    private static final Pattern FRACCION = Pattern.compile("^\\s*(?:[½¼¾⅓⅔⅛]|\\d+\\s*/\\s*\\d+)\\s*");

    private static final Collator ESPANOL;
    static {
        ESPANOL = Collator.getInstance(Locale.forLanguageTag("es-ES"));
        ESPANOL.setStrength(Collator.PRIMARY);   // a = á = A
    }

    /** Compara nombres de producto: alfabético ignorando la fracción; a igualdad, primero el entero. */
    public static final Comparator<String> NOMBRES = (a, b) -> {
        int c = ESPANOL.compare(sinFraccion(a), sinFraccion(b));
        if (c != 0) return c;
        c = Boolean.compare(tieneFraccion(a), tieneFraccion(b));
        return c != 0 ? c : ESPANOL.compare(a, b);
    };

    /** Productos de una misma sección. */
    public static final Comparator<Producto> EN_SECCION =
            Comparator.comparing(Producto::getNombre, NOMBRES).thenComparing(Producto::getId);

    /** Todos los productos: por sección (en su orden) y, dentro de cada una, alfabético. */
    public static final Comparator<Producto> POR_SECCION =
            Comparator.<Producto>comparingInt(p -> p.getCategoria().getOrden())
                    .thenComparing(p -> p.getCategoria().getId())
                    .thenComparing(EN_SECCION);

    private OrdenProductos() { }

    static String sinFraccion(String nombre) {
        return nombre == null ? "" : FRACCION.matcher(nombre).replaceFirst("").trim();
    }

    static boolean tieneFraccion(String nombre) {
        return nombre != null && FRACCION.matcher(nombre).find();
    }
}
