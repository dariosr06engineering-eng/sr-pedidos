package com.proyecto.backend.model;

import jakarta.persistence.*;

import java.math.BigDecimal;

/** Extra opcional para añadir a un producto (de momento solo se muestra en la carta). */
@Entity
@Table(name = "extras")
public class Extra {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, unique = true, length = 50)
    private String nombre;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal precio;

    @Column(nullable = false)
    private int orden = 0;

    @Column(nullable = false)
    private boolean disponible = true;

    public Integer getId() { return id; }
    public String getNombre() { return nombre; }
    public BigDecimal getPrecio() { return precio; }
    public int getOrden() { return orden; }
    public boolean isDisponible() { return disponible; }
}
