package com.proyecto.backend.repository;

import com.proyecto.backend.model.Extra;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ExtraRepository extends JpaRepository<Extra, Integer> {

    List<Extra> findByDisponibleTrueOrderByOrdenAscIdAsc();
}
