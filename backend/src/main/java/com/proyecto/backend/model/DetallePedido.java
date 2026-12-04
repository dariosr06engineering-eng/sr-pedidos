package com.proyecto.backend.model;

import jakarta.persistence.*;

import java.math.BigDecimal;

@Entity
@Table(name = "detalles_pedido")
public class DetallePedido {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pedido_id", nullable = false)
    private Pedido pedido;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "producto_id", nullable = false)
    private Producto producto;

    @Column(name = "nombre_producto_historico", nullable = false, length = 100)
    private String nombreProductoHistorico;

    @Column(nullable = false)
    private int cantidad;

    @Column(name = "precio_unitario_historico", nullable = false, precision = 10, scale = 2)
    private BigDecimal precioUnitarioHistorico;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal subtotal;

    protected DetallePedido() { }

    /** Congela nombre y precio actual del producto en el momento de la compra. */
    public DetallePedido(Producto producto, int cantidad) {
        this(producto, cantidad, producto.getPrecioUnitario());
    }

    /**
     * Congela el nombre del producto y el precio indicado: el que se autorizó en la pasarela al
     * empezar a pagar (así el pedido coincide con lo cobrado aunque el precio cambie entretanto).
     */
    public DetallePedido(Producto producto, int cantidad, BigDecimal precioUnitario) {
        if (cantidad <= 0) {
            throw new IllegalArgumentException("La cantidad debe ser mayor que 0");
        }
        this.producto = producto;
        this.nombreProductoHistorico = producto.getNombre();
        this.precioUnitarioHistorico = precioUnitario;
        this.cantidad = cantidad;
        this.subtotal = precioUnitarioHistorico.multiply(BigDecimal.valueOf(cantidad));
    }

    public Long getId() { return id; }
    public Pedido getPedido() { return pedido; }
    void setPedido(Pedido pedido) { this.pedido = pedido; }
    public Producto getProducto() { return producto; }
    public String getNombreProductoHistorico() { return nombreProductoHistorico; }
    public int getCantidad() { return cantidad; }
    public BigDecimal getPrecioUnitarioHistorico() { return precioUnitarioHistorico; }
    public BigDecimal getSubtotal() { return subtotal; }
}
