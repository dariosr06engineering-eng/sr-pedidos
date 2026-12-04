package com.proyecto.backend.config;

import com.proyecto.backend.service.PersonalService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Cierra la sesión del panel si su cuenta ya no está activa (por ejemplo, porque se cambió
 * PANEL_USUARIO o se desactivó la cuenta en la base de datos). La siguiente petición del panel
 * responde 401 y la pantalla vuelve al acceso.
 */
public class CuentaActivaFilter extends OncePerRequestFilter {

    private final PersonalService personal;

    public CuentaActivaFilter(PersonalService personal) {
        this.personal = personal;
    }

    private static final org.springframework.web.util.UrlPathHelper RUTAS =
            org.springframework.web.util.UrlPathHelper.defaultInstance;

    /**
     * Solo el panel. La ruta se compara YA DECODIFICADA (como la ven Spring MVC y Spring Security):
     * con getRequestURI(), "/%61pi/panel/…" se saltaba esta comprobación.
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return !RUTAS.getPathWithinApplication(req).startsWith("/api/panel/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof UsernamePasswordAuthenticationToken && auth.isAuthenticated()
                && !personal.cuentaActiva(auth.getName())) {
            HttpSession sesion = req.getSession(false);
            if (sesion != null) sesion.invalidate();
            SecurityContextHolder.clearContext();
        }
        chain.doFilter(req, res);
    }
}
