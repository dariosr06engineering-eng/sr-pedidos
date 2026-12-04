package com.proyecto.backend.model;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Entity
@Table(name = "productos")
public class Producto {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "categoria_id", nullable = false)
    private Categoria categoria;

    @Column(nullable = false, length = 100)
    private String nombre;

    @Column(columnDefinition = "text")
    private String descripcion;

    /** Contenido de un menú, un elemento por línea (null si no es un menú). */
    @Column(columnDefinition = "text")
    private String incluye;

    @Column(name = "precio_unitario", nullable = false, precision = 10, scale = 2)
    private BigDecimal precioUnitario;

    @Column(length = 16)
    private String emoji;

    /** Stock: false = agotado (lo cambia el personal desde el panel). */
    @Column(nullable = false)
    private boolean disponible = true;

    /** Códigos de alérgenos (GLUTEN, HUEVO, LACTEOS…). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private List<String> alergenos = new ArrayList<>();

    /** false = borrador deducido de los ingredientes, pendiente de confirmar por el local. */
    @Column(name = "alergenos_confirmados", nullable = false)
    private boolean alergenosConfirmados = false;

    /** Encendido a mano desde el panel fuera de su horario de noche hasta esta hora (null = sigue el horario). */
    @Column(name = "abierto_hasta")
    private java.time.OffsetDateTime abiertoHasta;

    public java.time.OffsetDateTime getAbiertoHasta() { return abiertoHasta; }
    public void setAbiertoHasta(java.time.OffsetDateTime abiertoHasta) { this.abiertoHasta = abiertoHasta; }

    /** Ingredientes fijos del producto (V7). Si alguno está agotado, el producto no se puede pedir. */
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "producto_ingredientes",
            joinColumns = @JoinColumn(name = "producto_id"),
            inverseJoinColumns = @JoinColumn(name = "ingrediente_id"))
    @OrderBy("orden ASC")
    private Set<Ingrediente> ingredientes = new LinkedHashSet<>();

    public Set<Ingrediente> getIngredientes() { return ingredientes; }

    /** Nombres de los ingredientes agotados que lleva (vacío si no le falta ninguno). */
    public List<String> getIngredientesAgotados() {
        return ingredientes.stream().filter(i -> !i.isDisponible()).map(Ingrediente::getNombre).toList();
    }

    public List<String> getAlergenos() { return alergenos == null ? List.of() : alergenos; }
    public boolean isAlergenosConfirmados() { return alergenosConfirmados; }

    /** Elementos del menú como lista (vacía si no es un menú). */
    public List<String> getIncluyeLista() {
        if (incluye == null || incluye.isBlank()) return List.of();
        return Arrays.stream(incluye.split("\\R")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    public Integer getId() { return id; }
    public Categoria getCategoria() { return categoria; }
    public void setCategoria(Categoria categoria) { this.categoria = categoria; }
    public String getNombre() { return nombre; }
    public void setNombre(String nombre) { this.nombre = nombre; }
    public String getDescripcion() { return descripcion; }
    public void setDescripcion(String descripcion) { this.descripcion = descripcion; }
    public String getIncluye() { return incluye; }
    public void setIncluye(String incluye) { this.incluye = incluye; }
    public BigDecimal getPrecioUnitario() { return precioUnitario; }
    public void setPrecioUnitario(BigDecimal precioUnitario) { this.precioUnitario = precioUnitario; }
    public String getEmoji() { return emoji; }
    public void setEmoji(String emoji) { this.emoji = emoji; }
    public boolean isDisponible() { return disponible; }
    public void setDisponible(boolean disponible) { this.disponible = disponible; }
}
