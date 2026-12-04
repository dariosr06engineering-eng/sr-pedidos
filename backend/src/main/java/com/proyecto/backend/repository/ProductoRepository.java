package com.proyecto.backend.repository;

import com.proyecto.backend.model.Producto;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ProductoRepository extends JpaRepository<Producto, Integer> {

    /** Todos los productos con su categoría e ingredientes (en una sola consulta, sin N+1). */
    @EntityGraph(attributePaths = {"categoria", "ingredientes"})
    @Override
    List<Producto> findAll(Sort sort);

    /** Productos con esos ids, con su categoría e ingredientes en una sola consulta (para registrar un pedido). */
    @EntityGraph(attributePaths = {"categoria", "ingredientes"})
    List<Producto> findByIdIn(Collection<Integer> ids);

    /** Marca todos los productos de una sección (categoría) como disponibles o agotados. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Producto p SET p.disponible = :disponible WHERE p.categoria.id = :categoriaId")
    int cambiarDisponibleCategoria(@Param("categoriaId") Integer categoriaId, @Param("disponible") boolean disponible);

    /** Quita la apertura a mano de los productos de una sección (vuelven a su horario). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Producto p SET p.abiertoHasta = null WHERE p.categoria.id = :categoriaId")
    int quitarAperturaCategoria(@Param("categoriaId") Integer categoriaId);
}
