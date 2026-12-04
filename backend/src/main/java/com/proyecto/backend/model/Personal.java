package com.proyecto.backend.model;

import jakarta.persistence.*;

/** Cuenta de acceso al panel del personal. La contraseña se guarda solo como hash Argon2. */
@Entity
@Table(name = "personal")
public class Personal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, unique = true, length = 50)
    private String usuario;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(nullable = false)
    private boolean activo = true;

    /** ADMIN (todo) o SEMIADMIN (todo menos entregar pedidos y encender/apagar el servicio online). */
    @Column(nullable = false, length = 20)
    private String rol = ADMIN;

    public static final String ADMIN = "ADMIN";
    public static final String SEMIADMIN = "SEMIADMIN";

    protected Personal() { }

    public Personal(String usuario, String passwordHash) {
        this(usuario, passwordHash, ADMIN);
    }

    public Personal(String usuario, String passwordHash, String rol) {
        this.usuario = usuario;
        this.passwordHash = passwordHash;
        this.rol = rol;
    }

    public Integer getId() { return id; }
    public String getUsuario() { return usuario; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public boolean isActivo() { return activo; }
    public void setActivo(boolean activo) { this.activo = activo; }
    public String getRol() { return rol; }
    public void setRol(String rol) { this.rol = rol; }
    public boolean esAdmin() { return ADMIN.equals(rol); }
}
