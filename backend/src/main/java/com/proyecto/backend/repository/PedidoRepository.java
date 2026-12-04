package com.proyecto.backend.repository;

import com.proyecto.backend.model.Pedido;
import com.proyecto.backend.model.enums.EstadoPedido;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PedidoRepository extends JpaRepository<Pedido, UUID> {

    /** Siguiente valor de la secuencia que numera los pedidos (P-000001, P-000002...). Nunca se reinicia. */
    @Query(value = "SELECT nextval('pedidos_numero_seq')", nativeQuery = true)
    long siguienteNumeroPedido();

    /** Pedido creado a partir de un cobro de la pasarela (uno como mucho). */
    Optional<Pedido> findByReferenciaPago(String referenciaPago);

    Optional<Pedido> findByNumeroPedido(String numeroPedido);

    /** Pedido del enlace «Mi pedido» (código secreto de 64 caracteres). */
    Optional<Pedido> findByTokenConsulta(String tokenConsulta);

    /** Pedidos en un intervalo (p. ej. la jornada de hoy), con sus líneas, más recientes primero. */
    @Query("""
            SELECT DISTINCT p FROM Pedido p LEFT JOIN FETCH p.detalles
            WHERE p.fechaPedido >= :desde AND p.fechaPedido < :hasta
            ORDER BY p.fechaPedido DESC""")
    List<Pedido> findEntre(@Param("desde") OffsetDateTime desde, @Param("hasta") OffsetDateTime hasta);

    /** Pedidos anteriores a una fecha, con sus líneas, del más antiguo al más reciente (informe semanal). */
    @Query("""
            SELECT DISTINCT p FROM Pedido p LEFT JOIN FETCH p.detalles
            WHERE p.fechaPedido < :hasta
            ORDER BY p.fechaPedido ASC""")
    List<Pedido> findAnteriores(@Param("hasta") OffsetDateTime hasta);

    /**
     * Marca el pedido como entregado SOLO si estaba en el estado indicado. Es una única sentencia
     * UPDATE: si llegan dos peticiones a la vez, solo una cambia la fila (la otra devuelve 0).
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Pedido p SET p.estado = :nuevo, p.entregadoEn = :cuando
            WHERE p.numeroPedido = :numero AND p.estado = :actual""")
    int cambiarEstadoSi(@Param("numero") String numero, @Param("actual") EstadoPedido actual,
                        @Param("nuevo") EstadoPedido nuevo, @Param("cuando") OffsetDateTime cuando);

    /** Borra los pagos de los pedidos anteriores a una fecha (la tabla pagos no borra en cascada). */
    @Modifying
    @Query(value = "DELETE FROM pagos WHERE pedido_id IN (SELECT id FROM pedidos WHERE fecha_pedido < :hasta)",
            nativeQuery = true)
    int borrarPagosAnteriores(@Param("hasta") OffsetDateTime hasta);

    /** Borra los pedidos anteriores a una fecha (sus líneas y tickets se borran en cascada). */
    @Modifying
    @Query(value = "DELETE FROM pedidos WHERE fecha_pedido < :hasta", nativeQuery = true)
    int borrarAnteriores(@Param("hasta") OffsetDateTime hasta);
}
