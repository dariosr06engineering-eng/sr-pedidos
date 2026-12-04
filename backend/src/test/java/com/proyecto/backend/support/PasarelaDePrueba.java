package com.proyecto.backend.support;

import com.proyecto.backend.pago.AvisoNoValidoException;
import com.proyecto.backend.pago.ClaveYaUsadaException;
import com.proyecto.backend.pago.PasarelaException;
import com.proyecto.backend.pago.PasarelaPago;
import com.proyecto.backend.pago.SesionPagoNoEncontradaException;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pasarela de pago SIMULADA, solo para los tests (no existe en la aplicación real). Se comporta
 * como Stripe en lo que importa: idempotencia por clave, cobro en dos pasos (autorizar → cobrar
 * una parte o cancelar), métodos que se cobran directamente (Bizum) y avisos firmados.
 *
 * Los tests "pagan" con {@link #pagarConTarjeta} / {@link #pagarConBizum} y comprueban lo que se
 * ha cobrado con {@link #cobrado}.
 */
public class PasarelaDePrueba implements PasarelaPago {

    /** Cabecera y valor de firma que esta pasarela acepta en sus avisos. */
    public static final String CABECERA_FIRMA = "Firma-Prueba";
    public static final String FIRMA_VALIDA = "firma-de-prueba";

    private static final Pattern AVISO = Pattern.compile("\"tipo\"\\s*:\\s*\"([^\"]+)\".*\"sesion\"\\s*:\\s*\"([^\"]+)\"");

    private static final class Cobro {
        final String id;
        final NuevoCobro datos;
        final long importe;
        Estado estado = Estado.PENDIENTE;
        String metodo;
        String referencia;
        long cobrado;
        long pagadoEn;
        boolean cancelado;
        int vecesCobrado;
        final Map<String, String> metaPago = new HashMap<>();

        Cobro(String id, NuevoCobro datos, long importe) {
            this.id = id;
            this.datos = datos;
            this.importe = importe;
        }
    }

    private final java.time.Clock reloj;
    private final Map<String, Cobro> cobros = new LinkedHashMap<>();
    private final java.util.List<String> caducadosPorTiempo = new java.util.ArrayList<>();

    public PasarelaDePrueba(java.time.Clock reloj) {
        this.reloj = reloj;
    }
    private final Map<String, String> sesionPorClave = new HashMap<>();
    private int secuencia;
    private boolean configurada = true;
    private boolean fallarAlCobrar;

    public synchronized void reiniciar() {
        cobros.clear();
        sesionPorClave.clear();
        caducadosPorTiempo.clear();
        configurada = true;
        fallarAlCobrar = false;
    }

    // ---------- PasarelaPago ----------

    @Override
    public String nombre() {
        return "prueba";
    }

    @Override
    public synchronized boolean configurada() {
        return configurada;
    }

    @Override
    public synchronized SesionPago crearSesion(NuevoCobro cobro, String claveIdempotencia) {
        String previa = sesionPorClave.get(claveIdempotencia);
        if (previa != null) {
            Cobro c = cobros.get(previa);
            if (!c.datos.equals(cobro)) throw new ClaveYaUsadaException();
            return new SesionPago(c.id, url(c.id));
        }
        String id = "cs_test_prueba" + (++secuencia);
        long importe = cobro.lineas().stream().mapToLong(l -> l.precioUnitarioCentimos() * l.cantidad()).sum();
        cobros.put(id, new Cobro(id, cobro, importe));
        sesionPorClave.put(claveIdempotencia, id);
        return new SesionPago(id, url(id));
    }

    private static String url(String id) {
        return "https://pago.prueba/" + id;
    }

    @Override
    public synchronized EstadoCobro consultar(String sesionId) {
        Cobro c = cobro(sesionId);
        return new EstadoCobro(c.id, c.estado, c.referencia, c.estado == Estado.COBRADO && c.cobrado > 0 ? c.cobrado : c.importe,
                c.metodo, c.datos.metadatos(), c.metaPago.get("incluidos"), c.pagadoEn);
    }

    @Override
    public Optional<String> sesionDelAviso(String cuerpo, Function<String, String> cabecera) {
        if (!FIRMA_VALIDA.equals(cabecera.apply(CABECERA_FIRMA))) throw new AvisoNoValidoException("Firma no válida.");
        Matcher m = AVISO.matcher(cuerpo);
        if (!m.find()) throw new AvisoNoValidoException("Aviso mal formado.");
        return "pago_completado".equals(m.group(1)) ? Optional.of(m.group(2)) : Optional.empty();
    }

    @Override
    public synchronized void cobrar(String referenciaPago, java.util.List<LineaCobro> lineas, String numeroPedido, String incluidos) {
        long importeCentimos = PasarelaPago.total(lineas);
        Cobro c = porReferencia(referenciaPago);
        if (fallarAlCobrar) throw new PasarelaException("Fallo simulado al cobrar.");
        if (c.estado != Estado.AUTORIZADO) throw new PasarelaException("El pago no está autorizado (" + c.estado + ").");
        if (importeCentimos <= 0 || importeCentimos > c.importe) throw new PasarelaException("Importe no válido: " + importeCentimos);
        c.cobrado = importeCentimos;
        c.vecesCobrado++;
        c.estado = Estado.COBRADO;
        c.metaPago.put("pedido", numeroPedido);
        c.metaPago.put("incluidos", incluidos);
    }

    @Override
    public synchronized void cancelar(String referenciaPago) {
        Cobro c = porReferencia(referenciaPago);
        c.cancelado = true;
        c.estado = Estado.NO_COMPLETADO;
    }

    @Override
    public synchronized void caducar(String sesionId) {
        Cobro c = cobros.get(sesionId);
        if (c == null || c.estado != Estado.PENDIENTE) return;   // ya pagado o cerrado
        c.estado = Estado.NO_COMPLETADO;
        caducadosPorTiempo.add(sesionId);
    }

    @Override
    public synchronized void anotarPedido(String referenciaPago, String numeroPedido) {
        porReferencia(referenciaPago).metaPago.put("pedido", numeroPedido);
    }

    // ---------- Para los tests ----------

    /** El cliente paga con tarjeta: el importe queda AUTORIZADO (retenido, sin cobrar). */
    public synchronized void pagarConTarjeta(String sesionId) {
        Cobro c = cobro(sesionId);
        if (c.estado != Estado.PENDIENTE) return;   // ya pagado: repetir no cambia nada
        c.estado = Estado.AUTORIZADO;
        c.metodo = "TARJETA";
        c.referencia = "pi_" + sesionId;
        c.pagadoEn = reloj.instant().getEpochSecond();
    }

    /** El cliente paga con Bizum: se cobra directamente el total (sin cobro en dos pasos). */
    public synchronized void pagarConBizum(String sesionId) {
        Cobro c = cobro(sesionId);
        if (c.estado != Estado.PENDIENTE) return;
        c.estado = Estado.COBRADO;
        c.metodo = "BIZUM";
        c.referencia = "pi_" + sesionId;
        c.pagadoEn = reloj.instant().getEpochSecond();
        c.cobrado = c.importe;
        c.vecesCobrado++;
    }

    /** Simula un cobro hecho en un intento anterior cuya respuesta se perdió (solo esos productos). */
    public synchronized void simularCobroPerdido(String sesionId, long importe, String incluidos) {
        Cobro c = cobro(sesionId);
        c.estado = Estado.COBRADO;
        c.cobrado = importe;
        c.vecesCobrado++;
        c.metaPago.put("incluidos", incluidos);
    }

    public synchronized void setConfigurada(boolean configurada) { this.configurada = configurada; }
    public synchronized void setFallarAlCobrar(boolean fallar) { this.fallarAlCobrar = fallar; }

    /** Céntimos cobrados de verdad (0 si no se ha cobrado nada). */
    public synchronized long cobrado(String sesionId) { return cobro(sesionId).cobrado; }
    public synchronized int vecesCobrado(String sesionId) { return cobro(sesionId).vecesCobrado; }
    public synchronized boolean cancelado(String sesionId) { return cobro(sesionId).cancelado; }
    public synchronized long autorizado(String sesionId) { return cobro(sesionId).importe; }
    public synchronized boolean caducadoPorTiempo(String sesionId) { return caducadosPorTiempo.contains(sesionId); }
    public synchronized NuevoCobro datos(String sesionId) { return cobro(sesionId).datos; }
    public synchronized String metadatoDelPago(String sesionId, String clave) { return cobro(sesionId).metaPago.get(clave); }

    private Cobro cobro(String sesionId) {
        Cobro c = cobros.get(sesionId);
        if (c == null) throw new SesionPagoNoEncontradaException();
        return c;
    }

    private Cobro porReferencia(String referencia) {
        return cobros.values().stream().filter(c -> referencia.equals(c.referencia)).findFirst()
                .orElseThrow(() -> new PasarelaException("Pago desconocido: " + referencia));
    }
}
