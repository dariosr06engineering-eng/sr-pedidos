package com.proyecto.backend.repository;

import com.proyecto.backend.model.Categoria;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CategoriaRepository extends JpaRepository<Categoria, Integer> {

    List<Categoria> findByActivaTrueOrderByOrdenAscIdAsc();
}
