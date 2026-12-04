package com.proyecto.backend.repository;

import com.proyecto.backend.model.Personal;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PersonalRepository extends JpaRepository<Personal, Integer> {

    Optional<Personal> findByUsuario(String usuario);

    /** ¿Hay alguna cuenta del panel activa? Sin ninguna, la web no acepta pedidos. */
    boolean existsByActivoTrue();

    boolean existsByUsuarioAndActivoTrue(String usuario);
}
