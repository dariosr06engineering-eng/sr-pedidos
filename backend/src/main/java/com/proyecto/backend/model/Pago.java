package com.proyecto.backend.model;

import com.proyecto.backend.model.enums.EstadoPago;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Intento de pago de un pedido. Nunca se almacenan datos de tarjeta. */
@Entity
@Table(name = "pagos")
public class Pago {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pedido_id", nullable = false)
    private Pedido pedido;

    @Column(name = "metodo_pago", nullable = false, length = 50)
    private String metodoPago;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EstadoPago estado = EstadoPago.PENDIENTE;

    @Column(name = "pasarela_transaccion_id", length = 255)
    private String pasarelaTransaccionId;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal monto;

    /** La fija PedidoService con el reloj de la aplicación (igual que fecha_pedido). */
    @Column(name = "fecha_pago", updatable = false)
    private OffsetDateTime fechaPago;

    public UUID getId() { return id; }
    public Pedido getPedido() { return pedido; }
    public void setPedido(Pedido pedido) { this.pedido = pedido; }
    public String getMetodoPago() { return metodoPago; }
    public void setMetodoPago(String metodoPago) { this.metodoPago = metodoPago; }
    public EstadoPago getEstado() { return estado; }
    public void setEstado(EstadoPago estado) { this.estado = estado; }
    public String getPasarelaTransaccionId() { return pasarelaTransaccionId; }
    public void setPasarelaTransaccionId(String id) { this.pasarelaTransaccionId = id; }
    public BigDecimal getMonto() { return monto; }
    public void setMonto(BigDecimal monto) { this.monto = monto; }
    public OffsetDateTime getFechaPago() { return fechaPago; }
    public void setFechaPago(OffsetDateTime fechaPago) { this.fechaPago = fechaPago; }
}
