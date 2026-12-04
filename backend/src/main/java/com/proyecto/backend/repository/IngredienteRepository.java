package com.proyecto.backend.repository;

import com.proyecto.backend.model.Ingrediente;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface IngredienteRepository extends JpaRepository<Ingrediente, Integer> {

    List<Ingrediente> findAllByOrderByOrdenAscNombreAsc();
}
