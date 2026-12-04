package com.proyecto.backend.service;

import com.proyecto.backend.dto.CrearPedidoRequest;
import com.proyecto.backend.dto.PanelDtos.CobroLocal;
import com.proyecto.backend.dto.PanelDtos.IngredientePanel;
import com.proyecto.backend.dto.PanelDtos.RegistrarPedidoRequest;
import com.proyecto.backend.model.DetallePedido;
import com.proyecto.backend.model.Pago;
import com.proyecto.backend.model.TicketImpresion;
import com.proyecto.backend.model.enums.EstadoPago;
import com.proyecto.backend.model.enums.OrigenPedido;
import com.proyecto.backend.repository.PagoRepository;
import com.proyecto.backend.repository.TicketImpresionRepository;
import com.proyecto.backend.dto.PanelDtos.PedidoPanel;
import com.proyecto.backend.dto.PanelDtos.ProductoPanel;
import com.proyecto.backend.model.Categoria;
import com.proyecto.backend.model.Ingrediente;
import com.proyecto.backend.model.Pedido;
import com.proyecto.backend.model.Producto;
import com.proyecto.backend.model.enums.EstadoPedido;
import com.proyecto.backend.repository.CategoriaRepository;
import com.proyecto.backend.repository.IngredienteRepository;
import com.proyecto.backend.repository.PedidoRepository;
import com.proyecto.backend.repository.ProductoRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Operaciones del personal: pedidos de la jornada, entregas y disponibilidad de productos. */
@Service
public class PanelService {

    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    private final PedidoRepository pedidos;
    private final ProductoRepository productos;
    private final CategoriaRepository categorias;
    private final IngredienteRepository ingredientes;
    private final HorarioService horario;
    private final PagoRepository pagos;
    private final TicketImpresionRepository tickets;
    private final ConfiguracionService configuracion;
    private final SecureRandom random = new SecureRandom();

    public PanelService(PedidoRepository pedidos, ProductoRepository productos, CategoriaRepository categorias,
                        IngredienteRepository ingredientes, HorarioService horario, PagoRepository pagos,
                        TicketImpresionRepository tickets, ConfiguracionService configuracion) {
        this.pagos = pagos;
        this.tickets = tickets;
        this.configuracion = configuracion;
        this.pedidos = pedidos;
        this.productos = productos;
        this.categorias = categorias;
        this.ingredientes = ingredientes;
        this.horario = horario;
    }

    /**
     * Pedidos de la jornada en curso (de las 03:00 a las 03:00 del día siguiente, hora de España),
     * más recientes primero. Así un pedido de las 23:40 sigue en el panel pasada la medianoche.
     */
    @Transactional(readOnly = true)
    public List<PedidoPanel> pedidosDeHoy() {
        ZonedDateTime inicio = horario.inicioJornada();
        List<Pedido> lista = pedidos.findEntre(inicio.toOffsetDateTime(), inicio.plusDays(1).toOffsetDateTime());
        Map<UUID, String> metodos = pagos.findByPedido_IdIn(lista.stream().map(Pedido::getId).toList()).stream()
                .collect(Collectors.toMap(pg -> pg.getPedido().getId(), Pago::getMetodoPago, (a, b) -> a));
        return lista.stream().map(p -> PedidoPanel.de(p, metodos.get(p.getId()))).toList();
    }

    /**
     * Registra un pedido hecho por teléfono o en el mostrador. Queda PENDIENTE_PAGO: se cobra al
     * entregarlo. Usa los precios de la base de datos y el tiempo de espera del local (el mismo que
     * ve la web). Los productos agotados o fuera de horario se aceptan: el panel ya avisa.
     */
    @Transactional
    public PedidoPanel registrarPedido(RegistrarPedidoRequest req) {
        if (req.origen() == OrigenPedido.ONLINE) {
            throw new PedidoInvalidoException("Desde el panel solo se registran pedidos por teléfono o en el local.");
        }
        Map<Integer, Integer> cantidades = new LinkedHashMap<>();
        for (CrearPedidoRequest.Linea l : req.lineas()) {
            cantidades.merge(l.productoId(), l.cantidad(), (a, b) -> Math.min(a + b, 99));
        }
        Map<Integer, Producto> catalogo = productos.findByIdIn(cantidades.keySet()).stream()
                .collect(Collectors.toMap(Producto::getId, Function.identity()));

        Pedido pedido = new Pedido();
        cantidades.forEach((id, cantidad) -> {
            Producto p = catalogo.get(id);
            if (p == null) throw new PedidoInvalidoException("El producto " + id + " no existe. Recarga el panel.");
            pedido.addDetalle(new DetallePedido(p, cantidad));
        });

        OffsetDateTime ahora = horario.ahora().toOffsetDateTime();
        pedido.setOrigen(req.origen());
        pedido.setNombreCliente(req.nombre().trim());
        pedido.setTelefonoContacto(req.telefono() == null || req.telefono().isBlank() ? null : req.telefono().trim());
        pedido.setFechaPedido(ahora);
        pedido.setRecogidaEstimada(ahora.plusMinutes(configuracion.obtener().getTiempoEsperaMin()));
        pedido.setNumeroPedido(String.format("P-%06d", pedidos.siguienteNumeroPedido()));
        pedido.setCodigoVerificacion(String.format("%04d", random.nextInt(10_000)));
        pedido.setEstado(EstadoPedido.PENDIENTE_PAGO);

        TicketImpresion ticket = new TicketImpresion();
        ticket.setPedido(pedido);
        pedidos.saveAndFlush(pedido);
        tickets.save(ticket);
        return PedidoPanel.de(pedido, null);
    }

    /**
     * Marca un pedido como entregado. Si estaba pendiente de pago (pedidos del panel), además lo
     * cobra con el método indicado (efectivo o tarjeta en el local), que es obligatorio. Si ya se
     * había entregado (desde esta u otra pantalla, o dos clics a la vez) lanza
     * {@link YaEntregadoException}: así el personal sabe que no debe entregarlo (ni cobrarlo) otra vez.
     */
    @Transactional
    public PedidoPanel marcarEntregado(String numeroPedido, CobroLocal cobro) {
        OffsetDateTime ahora = horario.ahora().toOffsetDateTime();
        Pedido actual = pedidos.findByNumeroPedido(numeroPedido)
                .orElseThrow(() -> new NoEncontradoException("No existe el pedido " + numeroPedido + "."));
        if (actual.getEstado() == EstadoPedido.PENDIENTE_PAGO && cobro == null) {
            throw new PedidoInvalidoException("El pedido " + numeroPedido + " está pendiente de pago: indica si lo "
                    + "ha pagado en efectivo o con tarjeta.");
        }

        // Un único UPDATE condicional: si llegan dos peticiones a la vez, solo una cambia el pedido
        int cambiados = actual.getEstado() == EstadoPedido.PENDIENTE_PAGO
                ? pedidos.cambiarEstadoSi(numeroPedido, EstadoPedido.PENDIENTE_PAGO, EstadoPedido.ENTREGADO, ahora)
                : pedidos.cambiarEstadoSi(numeroPedido, EstadoPedido.PAGADO, EstadoPedido.ENTREGADO, ahora);
        Pedido p = pedidos.findByNumeroPedido(numeroPedido)
                .orElseThrow(() -> new NoEncontradoException("No existe el pedido " + numeroPedido + "."));
        if (cambiados == 1) {
            String metodo;
            if (actual.getEstado() == EstadoPedido.PENDIENTE_PAGO) {
                Pago pago = new Pago();
                pago.setPedido(p);
                pago.setMetodoPago(cobro.name());
                pago.setMonto(p.getTotal());
                pago.setEstado(EstadoPago.COMPLETADO);
                pago.setFechaPago(ahora);
                pagos.save(pago);
                metodo = cobro.name();
            } else {
                metodo = pagos.findFirstByPedido_Id(p.getId()).map(Pago::getMetodoPago).orElse(null);
            }
            return PedidoPanel.de(p, metodo);
        }

        if (p.getEstado() == EstadoPedido.ENTREGADO) {
            String hora = p.getEntregadoEn() == null ? ""
                    : " a las " + p.getEntregadoEn().atZoneSameInstant(horario.getZona()).format(HORA);
            throw new YaEntregadoException("El pedido " + numeroPedido + " ya se entregó" + hora
                    + ". No lo entregues otra vez.");
        }
        throw new PedidoInvalidoException("El pedido " + numeroPedido + " no se puede entregar (estado: "
                + p.getEstado().name().toLowerCase().replace('_', ' ') + ").");
    }

    @Transactional(readOnly = true)
    public List<ProductoPanel> productos() {
        // Por sección (en su orden) y, dentro de cada una, alfabético como en la web
        return productos.findAll(Sort.by("id")).stream().sorted(OrdenProductos.POR_SECCION)
                .map(p -> ProductoPanel.de(p, horario)).toList();
    }

    /**
     * Activa o agota TODOS los productos de una sección (p. ej. "se acabó todo lo de la sección 4").
     * Si es una sección con franja (mañana, tarde o noche) y se activa fuera de su horario, queda abierta a mano hasta el
     * final de la jornada (03:00): sus productos se pueden pedir y la web no muestra el aviso de
     * horario. Agotarla quita también esa apertura.
     */
    @Transactional
    public List<ProductoPanel> cambiarDisponibleCategoria(Integer categoriaId, boolean disponible) {
        Categoria c = categorias.findById(categoriaId)
                .orElseThrow(() -> new NoEncontradoException("No existe la sección " + categoriaId + "."));
        if (c.tieneHorario()) {
            c.setAbiertaHasta(disponible && !horario.enHorario(c) ? horario.finJornada().toOffsetDateTime() : null);
            categorias.saveAndFlush(c);
            productos.quitarAperturaCategoria(categoriaId);
        }
        productos.cambiarDisponibleCategoria(categoriaId, disponible);
        return productos();
    }

    /** Vuelve a aplicar el horario normal a una sección con franja que se había abierto a mano. */
    @Transactional
    public List<ProductoPanel> volverAlHorario(Integer categoriaId) {
        Categoria c = categorias.findById(categoriaId)
                .orElseThrow(() -> new NoEncontradoException("No existe la sección " + categoriaId + "."));
        c.setAbiertaHasta(null);
        categorias.saveAndFlush(c);
        productos.quitarAperturaCategoria(categoriaId);
        return productos();
    }

    /** Ingredientes con los productos que los llevan. */
    @Transactional(readOnly = true)
    public List<IngredientePanel> ingredientes() {
        List<Producto> todos = productos.findAll(Sort.by("id")).stream().sorted(OrdenProductos.POR_SECCION).toList();
        return ingredientes.findAllByOrderByOrdenAscNombreAsc().stream()
                .map(i -> new IngredientePanel(i.getId(), i.getNombre(), i.isDisponible(),
                        todos.stream().filter(p -> p.getIngredientes().contains(i)).map(Producto::getNombre).toList()))
                .toList();
    }

    /** Marca un ingrediente como disponible o agotado: afecta a todos los productos que lo llevan. */
    @Transactional
    public List<IngredientePanel> cambiarDisponibleIngrediente(Integer id, boolean disponible) {
        Ingrediente i = ingredientes.findById(id)
                .orElseThrow(() -> new NoEncontradoException("No existe el componente " + id + "."));
        i.setDisponible(disponible);
        ingredientes.flush();
        return ingredientes();
    }

    /**
     * Enciende o apaga un producto.
     * - Encender: queda disponible y, si su sección tiene franja y ahora está fuera de horario, se abre a mano
     *   hasta el final de la jornada (03:00): se puede pedir ya.
     * - Apagar un producto abierto a mano mientras sigue fuera de horario: vuelve a su horario
     *   (no queda como agotado).
     * - Apagar en cualquier otro caso (también uno abierto a mano por la tarde y apagado ya de
     *   noche, o con su sección abierta): queda agotado y se quita la apertura a mano.
     */
    @Transactional
    public ProductoPanel cambiarDisponible(Integer id, boolean disponible) {
        Producto p = productos.findById(id)
                .orElseThrow(() -> new NoEncontradoException("No existe el producto " + id + "."));
        if (disponible) {
            p.setDisponible(true);
            if (horario.cerradoPorHorario(p)) p.setAbiertoHasta(horario.finJornada().toOffsetDateTime());
        } else if (horario.productoAbiertoAMano(p) && !horario.seccionAbierta(p.getCategoria())) {
            p.setAbiertoHasta(null);
        } else {
            p.setAbiertoHasta(null);
            p.setDisponible(false);
        }
        return ProductoPanel.de(p, horario);
    }
}
