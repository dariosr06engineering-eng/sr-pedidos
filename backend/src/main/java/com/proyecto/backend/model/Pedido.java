package com.proyecto.backend.model;

import com.proyecto.backend.model.enums.EstadoPedido;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "pedidos")
public class Pedido {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Null cuando la compra se hace como invitado. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "usuario_id")
    private Usuario usuario;

    @Column(name = "nombre_cliente", nullable = false, length = 100)
    private String nombreCliente;

    /** Email del cliente (null en los pedidos registrados desde el panel). */
    @Column(name = "email_contacto", length = 150)
    private String emailContacto;

    /** De dónde viene: la web (ONLINE) o el panel (TELEFONO, LOCAL). */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private com.proyecto.backend.model.enums.OrigenPedido origen = com.proyecto.backend.model.enums.OrigenPedido.ONLINE;

    @Column(name = "telefono_contacto", length = 20)
    private String telefonoContacto;

    /** Formato P-000123, generado a partir de la secuencia pedidos_numero_seq. */
    @Column(name = "numero_pedido", nullable = false, unique = true, length = 10)
    private String numeroPedido;

    /** Codigo de recogida de 4 digitos (texto para conservar ceros iniciales). */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "codigo_verificacion", nullable = false, length = 4)
    private String codigoVerificacion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EstadoPedido estado = EstadoPedido.PENDIENTE_PAGO;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal total = BigDecimal.ZERO;

    /** La fija PedidoService con el reloj de la aplicación (hora de España). */
    @Column(name = "fecha_pedido", updatable = false)
    private OffsetDateTime fechaPedido;

    /** fechaPedido + tiempo de espera configurado en ese momento. */
    @Column(name = "recogida_estimada")
    private OffsetDateTime recogidaEstimada;

    /** Cuándo lo marcó el personal como entregado (null si aún no se ha recogido). */
    @Column(name = "entregado_en")
    private OffsetDateTime entregadoEn;

    /** Identificador del intento de pago enviado por el navegador (pedidos anteriores a la pasarela real). */
    @Column(name = "clave_idempotencia", unique = true)
    private UUID claveIdempotencia;

    /** Cobro de la pasarela del que sale este pedido (p. ej. la sesión de Stripe). Uno por cobro: evita duplicados. */
    @Column(name = "referencia_pago", unique = true, length = 255)
    private String referenciaPago;

    /**
     * Código secreto del enlace «Mi pedido» (/#/mi-pedido/<token>): 64 caracteres hexadecimales al
     * azar (SecureRandom). Quien tiene el enlace ve el pedido; no se puede adivinar.
     */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "token_consulta", nullable = false, unique = true, length = 64, updatable = false)
    private String tokenConsulta = nuevoToken();

    private static final java.security.SecureRandom AZAR = new java.security.SecureRandom();

    /** 32 bytes al azar en hexadecimal (64 caracteres). */
    static String nuevoToken() {
        byte[] b = new byte[32];
        AZAR.nextBytes(b);
        return java.util.HexFormat.of().formatHex(b);
    }

    /** Productos pedidos que no entraron (agotados o fuera de horario). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "productos_no_incluidos", columnDefinition = "jsonb")
    private List<ProductoNoIncluido> productosNoIncluidos = new ArrayList<>();

    @OneToMany(mappedBy = "pedido", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<DetallePedido> detalles = new ArrayList<>();

    /** Añade una línea manteniendo coherentes la relación bidireccional y el total. */
    public void addDetalle(DetallePedido detalle) {
        detalle.setPedido(this);
        detalles.add(detalle);
        recalcularTotal();
    }

    public void recalcularTotal() {
        this.total = detalles.stream()
                .map(DetallePedido::getSubtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public UUID getId() { return id; }
    public Usuario getUsuario() { return usuario; }
    public void setUsuario(Usuario usuario) { this.usuario = usuario; }
    public String getNombreCliente() { return nombreCliente; }
    public void setNombreCliente(String nombreCliente) { this.nombreCliente = nombreCliente; }
    public com.proyecto.backend.model.enums.OrigenPedido getOrigen() { return origen; }
    public void setOrigen(com.proyecto.backend.model.enums.OrigenPedido origen) { this.origen = origen; }
    public String getEmailContacto() { return emailContacto; }
    public void setEmailContacto(String emailContacto) { this.emailContacto = emailContacto; }
    public String getTelefonoContacto() { return telefonoContacto; }
    public void setTelefonoContacto(String telefonoContacto) { this.telefonoContacto = telefonoContacto; }
    public String getNumeroPedido() { return numeroPedido; }
    public void setNumeroPedido(String numeroPedido) { this.numeroPedido = numeroPedido; }
    public String getCodigoVerificacion() { return codigoVerificacion; }
    public void setCodigoVerificacion(String codigoVerificacion) { this.codigoVerificacion = codigoVerificacion; }
    public EstadoPedido getEstado() { return estado; }
    public void setEstado(EstadoPedido estado) { this.estado = estado; }
    public BigDecimal getTotal() { return total; }
    public OffsetDateTime getFechaPedido() { return fechaPedido; }
    public void setFechaPedido(OffsetDateTime fechaPedido) { this.fechaPedido = fechaPedido; }
    public OffsetDateTime getRecogidaEstimada() { return recogidaEstimada; }
    public void setRecogidaEstimada(OffsetDateTime recogidaEstimada) { this.recogidaEstimada = recogidaEstimada; }
    public OffsetDateTime getEntregadoEn() { return entregadoEn; }
    public void setEntregadoEn(OffsetDateTime entregadoEn) { this.entregadoEn = entregadoEn; }
    public List<DetallePedido> getDetalles() { return detalles; }
    public List<ProductoNoIncluido> getProductosNoIncluidos() {
        return productosNoIncluidos == null ? List.of() : productosNoIncluidos;
    }
    public void setProductosNoIncluidos(List<ProductoNoIncluido> lista) { this.productosNoIncluidos = new ArrayList<>(lista); }
    public UUID getClaveIdempotencia() { return claveIdempotencia; }
    public void setClaveIdempotencia(UUID claveIdempotencia) { this.claveIdempotencia = claveIdempotencia; }
    public String getTokenConsulta() { return tokenConsulta; }
    public String getReferenciaPago() { return referenciaPago; }
    public void setReferenciaPago(String referenciaPago) { this.referenciaPago = referenciaPago; }
}
