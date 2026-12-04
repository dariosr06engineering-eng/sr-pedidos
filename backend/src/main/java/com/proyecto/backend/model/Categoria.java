package com.proyecto.backend.model;

import jakarta.persistence.*;

@Entity
@Table(name = "categorias")
public class Categoria {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, unique = true, length = 50)
    private String nombre;

    @Column(nullable = false)
    private int orden = 0;

    @Column(nullable = false)
    private boolean activa = true;

    @Column(length = 16)
    private String emoji;

    /** Aviso destacado (p. ej. horario). */
    @Column(length = 200)
    private String nota;

    /** Texto aclaratorio (p. ej. ingredientes base). */
    @Column(length = 300)
    private String detalle;

    /** Sus productos solo se venden en la franja de noche (ver HorarioService). */
    @Column(name = "solo_noche", nullable = false)
    private boolean soloNoche = false;

    /** Franja de mañana o de tarde (MANANA / TARDE), o null. La de noche va en solo_noche. */
    @Column(name = "franja", length = 10)
    private String franjaDia;

    /** Abierta a mano desde el panel fuera de su franja horaria hasta esta hora (null = sigue el horario). */
    @Column(name = "abierta_hasta")
    private java.time.OffsetDateTime abiertaHasta;

    public java.time.OffsetDateTime getAbiertaHasta() { return abiertaHasta; }
    public void setAbiertaHasta(java.time.OffsetDateTime abiertaHasta) { this.abiertaHasta = abiertaHasta; }

    public Integer getId() { return id; }
    public String getNombre() { return nombre; }
    public void setNombre(String nombre) { this.nombre = nombre; }
    public int getOrden() { return orden; }
    public void setOrden(int orden) { this.orden = orden; }
    public boolean isActiva() { return activa; }
    public void setActiva(boolean activa) { this.activa = activa; }
    public String getEmoji() { return emoji; }
    public void setEmoji(String emoji) { this.emoji = emoji; }
    public String getNota() { return nota; }
    public void setNota(String nota) { this.nota = nota; }
    public String getDetalle() { return detalle; }
    public void setDetalle(String detalle) { this.detalle = detalle; }
    public boolean isSoloNoche() { return soloNoche; }
    public void setSoloNoche(boolean soloNoche) { this.soloNoche = soloNoche; }

    /** Franja horaria en la que se venden sus productos, o null si se venden a cualquier hora. */
    public Franja getFranja() {
        if (soloNoche) return Franja.NOCHE;
        return franjaDia == null ? null : Franja.valueOf(franjaDia);
    }

    /** Fija la franja (null = a cualquier hora). NOCHE equivale a solo_noche = true. */
    public void setFranja(Franja franja) {
        this.soloNoche = franja == Franja.NOCHE;
        this.franjaDia = franja == null || franja == Franja.NOCHE ? null : franja.name();
    }

    /** ¿Sus productos solo se venden en una franja horaria (mañana, tarde o noche)? */
    public boolean tieneHorario() { return getFranja() != null; }
}
