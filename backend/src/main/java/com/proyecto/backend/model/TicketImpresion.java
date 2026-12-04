package com.proyecto.backend.model;

import com.proyecto.backend.model.enums.EstadoImpresion;
import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "tickets_impresion")
public class TicketImpresion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pedido_id", nullable = false, unique = true)
    private Pedido pedido;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado_impresion", nullable = false, length = 20)
    private EstadoImpresion estadoImpresion = EstadoImpresion.PENDIENTE;

    @Column(nullable = false)
    private int intentos = 0;

    @Column(name = "fecha_impresion")
    private OffsetDateTime fechaImpresion;

    public Long getId() { return id; }
    public Pedido getPedido() { return pedido; }
    public void setPedido(Pedido pedido) { this.pedido = pedido; }
    public EstadoImpresion getEstadoImpresion() { return estadoImpresion; }
    public void setEstadoImpresion(EstadoImpresion estado) { this.estadoImpresion = estado; }
    public int getIntentos() { return intentos; }
    public void setIntentos(int intentos) { this.intentos = intentos; }
    public OffsetDateTime getFechaImpresion() { return fechaImpresion; }
    public void setFechaImpresion(OffsetDateTime fechaImpresion) { this.fechaImpresion = fechaImpresion; }
}
