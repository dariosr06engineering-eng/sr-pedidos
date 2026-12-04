package com.proyecto.backend.dto;

import com.proyecto.backend.model.DetallePedido;
import com.proyecto.backend.model.Pedido;
import com.proyecto.backend.model.ProductoNoIncluido;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Justificante que se devuelve al frontend tras registrar el pedido.
 * `productosNoIncluidos` lista lo que se pidió pero no entró (agotado, fuera de horario o agotado mientras se pagaba):
 * no forma parte del pedido ni del importe cobrado. Se guarda en la base de datos, así que
 * también aparece al repetir la petición.
 */
public record PedidoResponse(
        String numeroPedido,
        String codigoVerificacion,
        String estado,
        String nombreCliente,
        String emailContacto,
        OffsetDateTime fechaPedido,
        OffsetDateTime recogidaEstimada,
        BigDecimal total,
        List<Linea> lineas,
        List<ProductoNoIncluido> productosNoIncluidos,
        /** Con qué se pagó: TARJETA, APPLE_PAY, GOOGLE_PAY, BIZUM… (null si no consta). */
        String metodoPago,
        /** Código secreto del enlace «Mi pedido» (/#/mi-pedido/<token>) para volver a ver el pedido. */
        String tokenConsulta
) {
    public record Linea(Integer productoId, String nombre, int cantidad, BigDecimal precioUnitario, BigDecimal subtotal) {
        public static Linea de(DetallePedido d) {
            return new Linea(d.getProducto().getId(), d.getNombreProductoHistorico(), d.getCantidad(),
                    d.getPrecioUnitarioHistorico(), d.getSubtotal());
        }
    }

    public static PedidoResponse de(Pedido p, String metodoPago) {
        return new PedidoResponse(
                p.getNumeroPedido(),
                p.getCodigoVerificacion(),
                p.getEstado().name(),
                p.getNombreCliente(),
                p.getEmailContacto(),
                p.getFechaPedido(),
                p.getRecogidaEstimada(),
                p.getTotal(),
                p.getDetalles().stream().map(Linea::de).toList(),
                List.copyOf(p.getProductosNoIncluidos()),
                metodoPago,
                p.getTokenConsulta()
        );
    }
}
