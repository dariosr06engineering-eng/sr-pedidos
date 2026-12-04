package com.proyecto.backend.service;

import com.proyecto.backend.model.Personal;
import com.proyecto.backend.repository.PersonalRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cuentas del panel del personal.
 *
 * - Administrador: PANEL_USUARIO y PANEL_PASSWORD (obligatorias, mínimo 10 caracteres). Puede todo.
 * - Semi-administrador (opcional): PANEL_SEMIADMIN_USUARIO y PANEL_SEMIADMIN_PASSWORD. Puede todo
 *   menos marcar pedidos como entregados y encender o apagar el servicio de pedidos online.
 *
 * Al arrancar, esas son las ÚNICAS cuentas activas:
 *  - si una cuenta no existe se crea, y si su contraseña o su rol han cambiado se actualizan;
 *  - cualquier otra cuenta (p. ej. la de un PANEL_USUARIO anterior) se desactiva;
 *  - si las variables del administrador faltan o no son válidas, se desactivan TODAS: el panel
 *    queda cerrado y la web deja de aceptar pedidos (nadie podría entregarlos en el local);
 *  - si las del semi-administrador no son válidas, solo se ignora esa cuenta (con un aviso).
 * En la base de datos solo se guarda el hash Argon2, nunca la contraseña.
 */
@Service
public class PersonalService implements UserDetailsService, ApplicationRunner {

    /** Rol de Spring Security de cualquier cuenta del panel (entrar en /api/panel/**). */
    public static final String ROL = "PERSONAL";
    /** Rol extra del administrador: entregar pedidos y encender/apagar el servicio online. */
    public static final String ROL_ADMIN = "ADMIN";
    static final int LONGITUD_MINIMA = 10;
    private static final Logger log = LoggerFactory.getLogger(PersonalService.class);

    private final PersonalRepository repo;
    private final PasswordEncoder encoder;
    private final String usuarioInicial;
    private final String passwordInicial;
    private final String usuarioSemiadmin;
    private final String passwordSemiadmin;

    /** Solo con la cuenta de administrador (sin semi-administrador). */
    public PersonalService(PersonalRepository repo, PasswordEncoder encoder, String usuarioInicial, String passwordInicial) {
        this(repo, encoder, usuarioInicial, passwordInicial, "", "");
    }

    @Autowired
    public PersonalService(PersonalRepository repo, PasswordEncoder encoder,
                           @Value("${app.panel.usuario:}") String usuarioInicial,
                           @Value("${app.panel.password:}") String passwordInicial,
                           @Value("${app.panel.semiadmin.usuario:}") String usuarioSemiadmin,
                           @Value("${app.panel.semiadmin.password:}") String passwordSemiadmin) {
        this.repo = repo;
        this.encoder = encoder;
        this.usuarioInicial = usuarioInicial == null ? "" : usuarioInicial.trim();
        this.passwordInicial = passwordInicial == null ? "" : passwordInicial;
        this.usuarioSemiadmin = usuarioSemiadmin == null ? "" : usuarioSemiadmin.trim();
        this.passwordSemiadmin = passwordSemiadmin == null ? "" : passwordSemiadmin;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String usuario) {
        Personal p = repo.findByUsuario(usuario)
                .filter(Personal::isActivo)
                .orElseThrow(() -> new UsernameNotFoundException("Usuario no encontrado"));
        String[] roles = p.esAdmin() ? new String[] { ROL, ROL_ADMIN } : new String[] { ROL };
        return User.withUsername(p.getUsuario()).password(p.getPasswordHash()).roles(roles).build();
    }

    /** ¿Hay alguna cuenta activa? Sin ella no se aceptan pedidos online. */
    @Transactional(readOnly = true)
    public boolean hayCuentaActiva() {
        return repo.existsByActivoTrue();
    }

    /** ¿Sigue activa esta cuenta? (Si no, se cierran sus sesiones abiertas.) */
    @Transactional(readOnly = true)
    public boolean cuentaActiva(String usuario) {
        return repo.existsByUsuarioAndActivoTrue(usuario);
    }

    /** Deja como únicas cuentas activas las de las variables de entorno. */
    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (usuarioInicial.isEmpty() || passwordInicial.isEmpty()) {
            desactivarTodasMenos();
            log.warn("Panel del personal SIN CUENTA: define PANEL_USUARIO y PANEL_PASSWORD y reinicia. "
                    + "Mientras tanto la web NO acepta pedidos.");
            return;
        }
        if (passwordInicial.length() < LONGITUD_MINIMA) {
            desactivarTodasMenos();
            log.error("PANEL_PASSWORD debe tener al menos {} caracteres. Panel cerrado y pedidos online "
                    + "desactivados hasta corregirlo.", LONGITUD_MINIMA);
            return;
        }
        guardar(usuarioInicial, passwordInicial, Personal.ADMIN);

        String semiadmin = null;
        if (usuarioSemiadmin.isEmpty() && passwordSemiadmin.isEmpty()) {
            // sin semi-administrador: es opcional
        } else if (usuarioSemiadmin.isEmpty() || passwordSemiadmin.length() < LONGITUD_MINIMA) {
            log.error("Cuenta de semi-administrador NO creada: PANEL_SEMIADMIN_USUARIO no puede estar vacío y "
                    + "PANEL_SEMIADMIN_PASSWORD debe tener al menos {} caracteres.", LONGITUD_MINIMA);
        } else if (usuarioSemiadmin.equals(usuarioInicial)) {
            log.error("Cuenta de semi-administrador NO creada: PANEL_SEMIADMIN_USUARIO no puede ser igual que PANEL_USUARIO.");
        } else {
            guardar(usuarioSemiadmin, passwordSemiadmin, Personal.SEMIADMIN);
            semiadmin = usuarioSemiadmin;
        }
        desactivarTodasMenos(usuarioInicial, semiadmin);
    }

    /** Crea la cuenta o, si ya existe, la activa y actualiza su contraseña y su rol. */
    private void guardar(String usuario, String password, String rol) {
        repo.findByUsuario(usuario).ifPresentOrElse(p -> {
            if (!encoder.matches(password, p.getPasswordHash())) {
                p.setPasswordHash(encoder.encode(password));
                log.info("Contraseña del panel actualizada para '{}'.", usuario);
            }
            p.setRol(rol);
            p.setActivo(true);
        }, () -> {
            repo.save(new Personal(usuario, encoder.encode(password), rol));
            log.info("Cuenta del panel creada: '{}' ({}).", usuario, rol);
        });
    }

    private void desactivarTodasMenos(String... usuarios) {
        java.util.Set<String> validas = java.util.Arrays.stream(usuarios).filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        repo.findAll().stream()
                .filter(p -> p.isActivo() && !validas.contains(p.getUsuario()))
                .forEach(p -> {
                    p.setActivo(false);
                    log.warn("Cuenta del panel '{}' desactivada (ya no es la de PANEL_USUARIO ni PANEL_SEMIADMIN_USUARIO).", p.getUsuario());
                });
    }
}
