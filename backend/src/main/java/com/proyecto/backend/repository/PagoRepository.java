package com.proyecto.backend.repository;

import com.proyecto.backend.model.Pago;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PagoRepository extends JpaRepository<Pago, UUID> {

    /** Pago de un pedido (para mostrar con qué se pagó en el justificante). */
    Optional<Pago> findFirstByPedido_Id(UUID pedidoId);

    /** Pagos de varios pedidos (una sola consulta: panel e informe semanal). */
    List<Pago> findByPedido_IdIn(Collection<UUID> pedidoIds);
}
