package com.proyecto.backend.dto;

import com.proyecto.backend.model.ConfiguracionLocal;
import com.proyecto.backend.model.Pedido;
import com.proyecto.backend.model.Producto;
import com.proyecto.backend.model.ProductoNoIncluido;
import com.proyecto.backend.service.HorarioService;
import com.proyecto.backend.model.enums.OrigenPedido;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** DTOs del panel del personal. */
public final class PanelDtos {

    private PanelDtos() { }

    public record LoginRequest(@NotBlank @Size(max = 50)
                               @Pattern(regexp = CrearPedidoRequest.SIN_CONTROL) String usuario,
                               @NotBlank @Size(max = 200) String password) { }

    /** @param rol ADMIN o SEMIADMIN (null si no hay sesión) */
    public record SesionResponse(boolean autenticado, String usuario, String rol) { }

    /**
     * Pedido tal y como lo ve el personal (incluye teléfono y código para verificar en el mostrador).
     *
     * @param origen     ONLINE (web), TELEFONO o LOCAL (registrados en el panel)
     * @param metodoPago con qué se pagó (TARJETA, BIZUM… en la web; EFECTIVO o TARJETA_LOCAL en el
     *                   mostrador), o null si aún no está cobrado (estado PENDIENTE_PAGO)
     */
    public record PedidoPanel(String numeroPedido, String codigoVerificacion, String estado,
                              String nombreCliente, String telefonoContacto,
                              OffsetDateTime fechaPedido, OffsetDateTime recogidaEstimada, OffsetDateTime entregadoEn,
                              BigDecimal total, List<PedidoResponse.Linea> lineas,
                              List<ProductoNoIncluido> productosNoIncluidos,
                              String origen, String metodoPago) {
        public static PedidoPanel de(Pedido p, String metodoPago) {
            return new PedidoPanel(p.getNumeroPedido(), p.getCodigoVerificacion(), p.getEstado().name(),
                    p.getNombreCliente(), p.getTelefonoContacto(),
                    p.getFechaPedido(), p.getRecogidaEstimada(), p.getEntregadoEn(), p.getTotal(),
                    p.getDetalles().stream().map(PedidoResponse.Linea::de).toList(),
                    List.copyOf(p.getProductosNoIncluidos()),
                    p.getOrigen().name(), metodoPago);
        }
    }

    /**
     * Pedido registrado por el personal (por teléfono o en el mostrador). Solo nombre y, si se
     * quiere, teléfono. Se paga al recogerlo. Se pueden añadir productos agotados o fuera de
     * horario (el personal sabe lo que tiene disponible): el panel solo avisa.
     */
    public record RegistrarPedidoRequest(
            @NotNull OrigenPedido origen,
            @NotBlank @Size(max = 100)
            @Pattern(regexp = CrearPedidoRequest.SIN_CONTROL, message = CrearPedidoRequest.MENSAJE_SIN_CONTROL)
            String nombre,
            @Size(max = 20)
            @Pattern(regexp = "^[0-9 +()-]*$", message = "solo puede contener dígitos, espacios y + ( ) -")
            String telefono,
            @NotEmpty @Size(max = 50)
            List<CrearPedidoRequest.@NotNull(message = "no puede haber líneas vacías") @Valid Linea> lineas
    ) { }

    /** Cómo pagó en el mostrador un pedido del panel (al entregarlo). */
    public enum CobroLocal { EFECTIVO, TARJETA_LOCAL }

    /** Al entregar: para los pedidos pendientes de pago, cómo se ha cobrado (obligatorio para ellos). */
    public record EntregarRequest(CobroLocal metodoPago) { }

    /**
     * @param franja             franja de su sección: MANANA, TARDE, NOCHE o null (a cualquier hora)
     * @param seccionEnHorario   la sección se vende ahora por horario (siempre true si no tiene franja)
     * @param seccionAbiertaHasta si una sección con franja está abierta a mano fuera de horario, hasta cuándo
     * @param horarioSeccion     texto de su franja (p. ej. "viernes a domingo, de 20:00 a 03:00") o null
     * @param fueraDeHorario     producto que ahora mismo no se vende por el horario de su sección
     * @param abiertoHasta       si se ha encendido a mano fuera de horario, hasta cuándo
     */
    public record ProductoPanel(Integer id, String nombre, Integer categoriaId, String categoria, boolean soloNoche,
                                String franja, BigDecimal precioUnitario, boolean disponible,
                                boolean seccionEnHorario, OffsetDateTime seccionAbiertaHasta, String horarioSeccion,
                                boolean fueraDeHorario, OffsetDateTime abiertoHasta) {
        public static ProductoPanel de(Producto p, HorarioService horario) {
            var c = p.getCategoria();
            return new ProductoPanel(p.getId(), p.getNombre(), c.getId(), c.getNombre(), c.isSoloNoche(),
                    c.getFranja() == null ? null : c.getFranja().name(), p.getPrecioUnitario(), p.isDisponible(),
                    horario.enHorario(c),
                    horario.abiertaFueraDeHorario(c) ? c.getAbiertaHasta() : null, horario.horarioTexto(c.getFranja()),
                    horario.cerradoPorHorario(p), horario.productoAbiertoAMano(p) ? p.getAbiertoHasta() : null);
        }
    }

    public record DisponibleRequest(@NotNull Boolean disponible) { }

    /** Ingrediente en el panel, con cuántos productos lo llevan. */
    public record IngredientePanel(Integer id, String nombre, boolean disponible, List<String> productos) { }

    public record Configuracion(boolean pedidosOnlineActivos, int tiempoEsperaMin, OffsetDateTime actualizadoEn) {
        public static Configuracion de(ConfiguracionLocal c) {
            return new Configuracion(c.isPedidosOnlineActivos(), c.getTiempoEsperaMin(), c.getActualizadoEn());
        }
    }

    public record ActualizarConfiguracion(Boolean pedidosOnlineActivos,
                                          @Min(ConfiguracionLocal.ESPERA_MIN) @Max(ConfiguracionLocal.ESPERA_MAX)
                                          Integer tiempoEsperaMin) { }
}
