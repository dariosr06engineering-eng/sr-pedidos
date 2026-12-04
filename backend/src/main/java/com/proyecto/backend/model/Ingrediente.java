package com.proyecto.backend.model;

import jakarta.persistence.*;

/** Ingrediente de los productos. Si se agota, no se puede pedir nada que lo lleve (migración V7). */
@Entity
@Table(name = "ingredientes")
public class Ingrediente {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, unique = true, length = 50)
    private String nombre;

    @Column(nullable = false)
    private boolean disponible = true;

    @Column(nullable = false)
    private int orden = 0;

    protected Ingrediente() { }

    /** Solo para los tests unitarios. */
    public Ingrediente(String nombre, boolean disponible) {
        this.nombre = nombre;
        this.disponible = disponible;
    }

    public Integer getId() { return id; }
    public String getNombre() { return nombre; }
    public boolean isDisponible() { return disponible; }
    public void setDisponible(boolean disponible) { this.disponible = disponible; }
    public int getOrden() { return orden; }
}
