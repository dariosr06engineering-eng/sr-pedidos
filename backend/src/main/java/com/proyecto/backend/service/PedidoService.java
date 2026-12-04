package com.proyecto.backend.service;

import com.proyecto.backend.dto.CrearPedidoRequest;
import com.proyecto.backend.dto.PedidoResponse;
import com.proyecto.backend.model.*;
import com.proyecto.backend.model.ProductoNoIncluido.Motivo;
import com.proyecto.backend.model.enums.EstadoPago;
import com.proyecto.backend.model.enums.EstadoPedido;
import com.proyecto.backend.pago.PasarelaPago;
import com.proyecto.backend.pago.PasarelaPago.EstadoCobro;
import com.proyecto.backend.pago.PasarelaPago.LineaCobro;
import com.proyecto.backend.pago.PasarelaPago.NuevoCobro;
import com.proyecto.backend.pago.PasarelaPago.SesionPago;
import com.proyecto.backend.repository.PagoRepository;
import com.proyecto.backend.repository.PedidoRepository;
import com.proyecto.backend.repository.ProductoRepository;
import com.proyecto.backend.repository.TicketImpresionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Pedidos con pago real a través de la pasarela (cobro en dos pasos).
 *
 * 1. {@link #iniciarCobro}: comprueba qué se puede pedir, calcula el importe con los precios de la
 *    base de datos y crea el cobro en la pasarela. En la base de datos NO se guarda nada: el
 *    contenido del pedido viaja en los metadatos del cobro ({@link DatosCobro}).
 * 2. El cliente paga en la página de la pasarela. Con tarjeta el importe solo queda autorizado.
 * 3. {@link #confirmar} (al volver el cliente o al llegar el aviso firmado de la pasarela, lo que
 *    ocurra antes): vuelve a comprobar el pedido, cobra SOLO lo que se puede servir (lo demás se
 *    libera sin cobrarse) y entonces registra el pedido PAGADO + líneas + pago + ticket en una
 *    transacción. Si ya no queda nada que servir, libera la retención y no registra nada.
 *
 * Así en la base de datos solo existen pedidos pagados, y nunca se cobra lo que no se puede servir
 * (salvo con métodos sin cobro en dos pasos, como Bizum, que llegan ya cobrados).
 */
@Service
public class PedidoService {

    private static final Logger log = LoggerFactory.getLogger(PedidoService.class);
    private static final String DESCRIPCION_COBRO = "Pedido online · Pedidos SR";
    private static final String NO_DISPONIBLE = "Producto no disponible";
    /** Metadato del cobro con el tiempo límite para pagar (segundos desde 1970). */
    static final String META_LIMITE = "limite";
    private static final long MARGEN_LIMITE_SEGUNDOS = 60;

    static final String MSG_NO_COMPLETADO = "No se ha completado el pedido y no se ha realizado ningún cargo: puede que "
            + "no se terminara el pago a tiempo o que, mientras pagabas, se agotaran los productos o el local dejara de "
            + "aceptar pedidos. Puedes volver a intentarlo.";
    static final String MSG_LOCAL_CERRADO = "El local ha dejado de aceptar pedidos online mientras pagabas. "
            + "No se te ha cobrado nada: la retención de tu tarjeta se libera.";
    static final String MSG_AGOTADO = "Mientras pagabas se han agotado los productos de tu pedido. "
            + "No se te ha cobrado nada: la retención de tu tarjeta se libera.";

    private final SecureRandom random = new SecureRandom();

    private final PedidoRepository pedidos;
    private final ProductoRepository productos;
    private final PagoRepository pagos;
    private final TicketImpresionRepository tickets;
    private final HorarioService horario;
    private final ConfiguracionService configuracion;
    private final PasarelaPago pasarela;
    private final JdbcTemplate jdbc;
    private final CaducadorPagos caducador;
    private final TransactionTemplate tx;
    /** Tiempo que tiene el cliente para pagar desde que pulsa «Ir a pagar». */
    private final Duration tiempoPago;

    public PedidoService(PedidoRepository pedidos, ProductoRepository productos, PagoRepository pagos,
                         TicketImpresionRepository tickets, HorarioService horario,
                         ConfiguracionService configuracion, PasarelaPago pasarela, JdbcTemplate jdbc,
                         CaducadorPagos caducador, TransactionTemplate tx,
                         @Value("${app.pago.tiempo-maximo-minutos:5}") int tiempoPagoMinutos) {
        this.pedidos = pedidos;
        this.productos = productos;
        this.pagos = pagos;
        this.tickets = tickets;
        this.horario = horario;
        this.configuracion = configuracion;
        this.pasarela = pasarela;
        this.jdbc = jdbc;
        this.caducador = caducador;
        this.tx = tx;
        if (tiempoPagoMinutos < 1 || tiempoPagoMinutos > 60) {
            throw new IllegalArgumentException("TIEMPO_PAGO_MINUTOS debe estar entre 1 y 60 (ahora: " + tiempoPagoMinutos + ").");
        }
        this.tiempoPago = Duration.ofMinutes(tiempoPagoMinutos);
    }

    // =====================================================================================
    // 1. Iniciar el cobro
    // =====================================================================================

    /** Cobro creado en la pasarela: a dónde enviar al cliente y lo que ya se sabe que no entra. */
    public record CobroIniciado(String sesionId, String urlPago, BigDecimal total,
                                List<ProductoNoIncluido> productosNoIncluidos) { }

    /**
     * Prepara el cobro. No guarda nada en la base de datos.
     *
     * @param urlBase dirección pública de la web (p. ej. http://localhost:8080), para volver tras pagar
     * @throws ServicioNoDisponibleException si el local no acepta pedidos (503)
     * @throws PedidoInvalidoException      si no queda nada que se pueda pedir (422)
     */
    public CobroIniciado iniciarCobro(CrearPedidoRequest req, UUID claveIdempotencia, String urlBase) {
        ConfiguracionLocal config = configuracion.obtener();
        if (!configuracion.aceptaPedidos(config)) {
            throw new ServicioNoDisponibleException(
                    "Ahora mismo el local no está aceptando pedidos online. No se ha realizado ningún cargo.");
        }

        // Agrupar cantidades por producto (por si el mismo producto llega repetido)
        Map<Integer, Integer> cantidades = new LinkedHashMap<>();
        for (CrearPedidoRequest.Linea l : req.lineas()) {
            cantidades.merge(l.productoId(), l.cantidad(), (a, b) -> Math.min(a + b, 99));
        }
        Map<Integer, Producto> catalogo = cargar(cantidades.keySet());

        List<DatosCobro.Linea> lineas = new ArrayList<>();
        List<DatosCobro.Excluido> excluidos = new ArrayList<>();
        List<LineaCobro> lineasPago = new ArrayList<>();
        List<ProductoNoIncluido> noIncluidos = new ArrayList<>();
        cantidades.forEach((id, cantidad) -> {
            Producto p = catalogo.get(id);
            Motivo motivo = p == null ? Motivo.AGOTADO : horario.motivoNoDisponible(p);
            if (motivo != null) {
                excluidos.add(new DatosCobro.Excluido(id, motivo));
                noIncluidos.add(new ProductoNoIncluido(id, p == null ? NO_DISPONIBLE : p.getNombre(), motivo));
                return;
            }
            long precio = centimos(p.getPrecioUnitario());
            lineas.add(new DatosCobro.Linea(id, cantidad, precio));
            lineasPago.add(new LineaCobro(p.getNombre(), precio, cantidad));
        });
        if (lineas.isEmpty()) {
            throw new PedidoInvalidoException("Ninguno de los productos de tu cesta se puede pedir ahora mismo. "
                    + "No se ha realizado ningún cargo.");
        }

        String email = req.email().trim();
        DatosCobro.Datos datos = new DatosCobro.Datos(req.nombre().trim(), email, vacioANull(req.telefono()),
                lineas, excluidos);
        // Tiempo límite para pagar: hasta «limite»; después la pasarela no deja pagar y no se cobra nada
        Instant ahora = horario.ahora().toInstant();
        Instant limite = ahora.plus(tiempoPago);
        Map<String, String> metadatos = new LinkedHashMap<>(DatosCobro.aMetadatos(datos));
        metadatos.put(META_LIMITE, String.valueOf(limite.getEpochSecond()));
        NuevoCobro cobro = new NuevoCobro(lineasPago, email, DESCRIPCION_COBRO, metadatos,
                urlBase + "/?pago={CHECKOUT_SESSION_ID}#/pago",
                urlBase + "/#/checkout",
                caducidadEnLaPasarela(ahora, limite));
        SesionPago sesion = pasarela.crearSesion(cobro, claveIdempotencia.toString());
        caducador.programar(sesion.id(), tiempoPago);
        return new CobroIniciado(sesion.id(), sesion.url(), euros(datos.totalCentimos()), noIncluidos);
    }

    /** Minutos que tiene el cliente para pagar (se le avisa antes de ir a la pasarela). */
    public int tiempoPagoMinutos() {
        return (int) tiempoPago.toMinutes();
    }

    /**
     * Caducidad de respaldo en la propia pasarela (Stripe no deja menos de 30 minutos). Se redondea
     * al minuto para que repetir la misma petición (misma clave de idempotencia) en el mismo minuto
     * envíe exactamente los mismos datos.
     */
    static Instant caducidadEnLaPasarela(Instant ahora, Instant limite) {
        Instant minimo = ahora.truncatedTo(ChronoUnit.MINUTES).plus(Duration.ofMinutes(31));
        Instant conMargen = limite.truncatedTo(ChronoUnit.MINUTES).plus(Duration.ofMinutes(2));
        return conMargen.isAfter(minimo) ? conMargen : minimo;
    }

    /** ¿Pagó el cliente después del tiempo límite? (con un minuto de margen por el reloj de la pasarela) */
    private boolean pagadoFueraDeTiempo(EstadoCobro cobro) {
        String limite = cobro.metadatos().get(META_LIMITE);
        if (limite == null) return false;
        long pagadoEn = cobro.pagadoEn() > 0 ? cobro.pagadoEn() : horario.ahora().toEpochSecond();
        return pagadoEn > Long.parseLong(limite) + MARGEN_LIMITE_SEGUNDOS;
    }

    // =====================================================================================
    // 2. Confirmar el pago y registrar el pedido
    // =====================================================================================

    /** Resultado de confirmar un cobro. */
    public sealed interface ResultadoPago permits Pagado, Pendiente, NoCompletado, YaNoDisponible { }

    /** Pagado: el pedido está registrado (ahora o antes). */
    public record Pagado(PedidoResponse pedido) implements ResultadoPago { }

    /** El cliente aún no ha pagado, o el pago se está procesando. */
    public record Pendiente() implements ResultadoPago { }

    /** No se ha cobrado nada ni se ha registrado ningún pedido. */
    public record NoCompletado(String mensaje) implements ResultadoPago { }

    /**
     * Este cobro ya se registró como pedido, pero ese pedido ya no está en la base de datos (el
     * informe semanal vacía los pedidos de las semanas terminadas). No se vuelve a crear.
     */
    public record YaNoDisponible(String numeroPedido, String mensaje) implements ResultadoPago { }

    /**
     * Confirma un cobro: si está pagado (o autorizado), registra el pedido. Se puede llamar las veces
     * que haga falta y a la vez (aviso de la pasarela + regreso del cliente): un cobro crea como
     * mucho un pedido, y solo se cobra una vez.
     */
    public ResultadoPago confirmar(String sesionId) {
        // 1. ¿Ya está registrado? (sin preguntar a la pasarela)
        ResultadoPago ya = tx.execute(s -> yaRegistrado(sesionId));
        if (ya != null) return ya;

        // 2. Estado en la pasarela, FUERA de la transacción: mientras se espera su respuesta no se
        //    ocupa ninguna conexión de la base de datos (consultar cobros inventados no la agota).
        EstadoCobro previo = pasarela.consultar(sesionId);
        if (previo.estado() == PasarelaPago.Estado.PENDIENTE) return new Pendiente();
        if (previo.estado() == PasarelaPago.Estado.NO_COMPLETADO) return new NoCompletado(MSG_NO_COMPLETADO);

        // 3. Pagado o autorizado: se registra con el cobro bloqueado (y se vuelve a consultar dentro,
        //    por si otro proceso lo ha cobrado o cancelado mientras tanto)
        return tx.execute(s -> registrar(sesionId));
    }

    /** Pedido ya registrado para este cobro, o null si aún no lo está. */
    private ResultadoPago yaRegistrado(String sesionId) {
        Optional<Pedido> pedido = pedidos.findByReferenciaPago(sesionId);
        if (pedido.isPresent()) return new Pagado(respuesta(pedido.get()));
        // El pedido ya se registró, pero el informe semanal lo ha vaciado: NO se vuelve a crear
        // (si no, un enlace de pago antiguo daría un pedido nuevo cada semana sin pagarlo)
        List<String> numero = jdbc.queryForList(
                "SELECT numero_pedido FROM cobros_procesados WHERE referencia_pago = ?", String.class, sesionId);
        if (!numero.isEmpty()) {
            return new YaNoDisponible(numero.get(0), "Este pago ya se registró como el pedido " + numero.get(0)
                    + ", que es de una semana anterior y ya no está disponible. No se te ha cobrado nada más.");
        }
        return null;
    }

    private ResultadoPago registrar(String sesionId) {
        // Un solo proceso a la vez por cobro (el resto espera y después encuentra el pedido ya creado)
        jdbc.queryForObject("SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtext(?))) AS bloqueo", Integer.class, sesionId);

        ResultadoPago ya = yaRegistrado(sesionId);
        if (ya != null) return ya;

        EstadoCobro cobro = pasarela.consultar(sesionId);
        switch (cobro.estado()) {
            case PENDIENTE: return new Pendiente();
            case NO_COMPLETADO: return new NoCompletado(MSG_NO_COMPLETADO);
            default: break;
        }

        DatosCobro.Datos datos;
        try {
            datos = DatosCobro.deMetadatos(cobro.metadatos());
        } catch (RuntimeException e) {
            log.error("Cobro {} con datos que no son de un pedido de esta web: {}", sesionId, e.getMessage());
            throw new IllegalStateException("Cobro con datos no válidos: " + sesionId, e);
        }
        if (cobro.estado() == PasarelaPago.Estado.AUTORIZADO && datos.totalCentimos() != cobro.importeCentimos()) {
            log.error("Cobro {}: el importe autorizado ({}) no coincide con el pedido ({}). No se cobra.",
                    sesionId, cobro.importeCentimos(), datos.totalCentimos());
            throw new IllegalStateException("El importe autorizado no coincide con el pedido: " + sesionId);
        }

        boolean autorizado = cobro.estado() == PasarelaPago.Estado.AUTORIZADO;
        if (pagadoFueraDeTiempo(cobro)) {
            if (autorizado) {
                pasarela.cancelar(cobro.referenciaPago());
                return new NoCompletado("Se ha acabado el tiempo para pagar (" + tiempoPago.toMinutes()
                        + " minutos), así que no se ha realizado ningún cargo: la retención de tu tarjeta se libera. "
                        + "Vuelve a tu pedido para pagarlo de nuevo.");
            }
            // Ya cobrado (p. ej. Bizum) aunque fuera de tiempo: solo puede pasar si el cierre programado no llegó
            log.warn("Cobro {} pagado fuera de tiempo y ya cobrado ({}): se registra el pedido.", sesionId, cobro.metodo());
        }
        if (autorizado && !configuracion.aceptaPedidos(configuracion.obtener())) {
            pasarela.cancelar(cobro.referenciaPago());
            return new NoCompletado(MSG_LOCAL_CERRADO);
        }

        Set<Integer> ids = new HashSet<>();
        datos.lineas().forEach(l -> ids.add(l.productoId()));
        datos.excluidos().forEach(e -> ids.add(e.productoId()));
        Map<Integer, Producto> catalogo = cargar(ids);

        // Lo que ya no se podía pedir al empezar a pagar (no se autorizó)
        List<ProductoNoIncluido> noIncluidos = new ArrayList<>();
        for (DatosCobro.Excluido e : datos.excluidos()) {
            Producto p = catalogo.get(e.productoId());
            noIncluidos.add(new ProductoNoIncluido(e.productoId(), p == null ? NO_DISPONIBLE : p.getNombre(), e.motivo()));
        }

        // Si ya se cobró en un intento anterior cuya respuesta se perdió, se respeta lo que se cobró
        Set<Integer> yaCobrados = cobro.estado() == PasarelaPago.Estado.COBRADO && cobro.incluidos() != null
                ? DatosCobro.deIncluidos(cobro.incluidos()) : null;

        Pedido pedido = new Pedido();
        for (DatosCobro.Linea l : datos.lineas()) {
            Producto p = catalogo.get(l.productoId());
            Motivo motivo;
            if (autorizado) {
                motivo = p == null ? Motivo.AGOTADO : horario.motivoNoDisponible(p);   // se vuelve a comprobar
            } else if (yaCobrados != null) {
                motivo = yaCobrados.contains(l.productoId()) ? null : Motivo.AGOTADO;
            } else {
                motivo = null;   // cobrado directamente (p. ej. Bizum): entra todo lo que se pagó
            }
            if (motivo == null && p == null) {
                log.error("Cobro {}: el producto {} se cobró pero ya no existe. Revisar a mano.", sesionId, l.productoId());
                motivo = Motivo.AGOTADO;
            }
            if (motivo != null) {
                noIncluidos.add(new ProductoNoIncluido(l.productoId(), p == null ? NO_DISPONIBLE : p.getNombre(), motivo));
            } else {
                pedido.addDetalle(new DetallePedido(p, l.cantidad(), euros(l.precioCentimos())));
            }
        }

        if (pedido.getDetalles().isEmpty()) {
            if (autorizado) {
                pasarela.cancelar(cobro.referenciaPago());
                return new NoCompletado(MSG_AGOTADO);
            }
            log.error("Cobro {} ya cobrado sin productos que registrar. Revisar a mano en la pasarela.", sesionId);
            throw new IllegalStateException("Cobro ya cobrado sin productos: " + sesionId);
        }

        // Registrar pedido + líneas + pago + ticket
        OffsetDateTime ahora = horario.ahora().toOffsetDateTime();
        ConfiguracionLocal config = configuracion.obtener();
        pedido.setReferenciaPago(sesionId);
        pedido.setNombreCliente(datos.nombre());
        pedido.setEmailContacto(datos.email());
        pedido.setTelefonoContacto(datos.telefono());
        pedido.setFechaPedido(ahora);
        pedido.setRecogidaEstimada(ahora.plusMinutes(config.getTiempoEsperaMin()));
        pedido.setProductosNoIncluidos(noIncluidos);
        pedido.setNumeroPedido(String.format("P-%06d", pedidos.siguienteNumeroPedido()));
        pedido.setCodigoVerificacion(String.format("%04d", random.nextInt(10_000)));
        pedido.setEstado(EstadoPedido.PAGADO);

        Pago pago = new Pago();
        pago.setPedido(pedido);
        pago.setMetodoPago(cobro.metodo() == null ? "TARJETA" : cobro.metodo());
        pago.setMonto(pedido.getTotal());
        pago.setPasarelaTransaccionId(cobro.referenciaPago());
        pago.setEstado(EstadoPago.COMPLETADO);
        pago.setFechaPago(ahora);

        TicketImpresion ticket = new TicketImpresion();
        ticket.setPedido(pedido);

        // Primero se escribe todo (si algo falla, no se cobra)…
        pedidos.saveAndFlush(pedido);
        pagos.saveAndFlush(pago);
        tickets.saveAndFlush(ticket);
        // Este cobro ya tiene pedido: queda apuntado aunque el informe semanal vacíe el pedido
        jdbc.update("INSERT INTO cobros_procesados (referencia_pago, numero_pedido, procesado_en) VALUES (?, ?, ?)",
                sesionId, pedido.getNumeroPedido(), ahora);

        // …y por último se cobra. Si el cobro falla, se deshace todo y no queda pedido.
        if (autorizado) {
            Set<Integer> incluidos = pedido.getDetalles().stream().map(d -> d.getProducto().getId())
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            List<LineaCobro> cobradas = pedido.getDetalles().stream()
                    .map(d -> new LineaCobro(d.getNombreProductoHistorico(), centimos(d.getPrecioUnitarioHistorico()), d.getCantidad()))
                    .toList();
            pasarela.cobrar(cobro.referenciaPago(), cobradas, pedido.getNumeroPedido(), DatosCobro.aIncluidos(incluidos));
        } else {
            pasarela.anotarPedido(cobro.referenciaPago(), pedido.getNumeroPedido());
        }
        log.info("Pedido {} registrado (pago {} con {}).", pedido.getNumeroPedido(), sesionId, pago.getMetodoPago());
        return new Pagado(PedidoResponse.de(pedido, pago.getMetodoPago()));
    }

    // =====================================================================================
    // 3. Consultar un pedido con su enlace («Mi pedido»)
    // =====================================================================================

    /** Pedido del enlace «Mi pedido», o vacío si no existe (o ya se vació con el informe semanal). */
    @Transactional(readOnly = true)
    public Optional<PedidoResponse> porToken(String token) {
        return pedidos.findByTokenConsulta(token).map(this::respuesta);
    }

    // =====================================================================================

    private PedidoResponse respuesta(Pedido p) {
        String metodo = pagos.findFirstByPedido_Id(p.getId()).map(Pago::getMetodoPago).orElse(null);
        return PedidoResponse.de(p, metodo);
    }

    private Map<Integer, Producto> cargar(Collection<Integer> ids) {
        // Una sola consulta con categoría e ingredientes (sin una consulta extra por producto)
        return productos.findByIdIn(ids).stream().collect(Collectors.toMap(Producto::getId, Function.identity()));
    }

    static long centimos(BigDecimal euros) {
        return euros.movePointRight(2).longValueExact();
    }

    static BigDecimal euros(long centimos) {
        return BigDecimal.valueOf(centimos, 2);
    }

    private static String vacioANull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }
}
