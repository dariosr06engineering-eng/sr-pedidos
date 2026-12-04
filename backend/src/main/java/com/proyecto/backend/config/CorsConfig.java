package com.proyecto.backend.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Orígenes del frontend autorizados a llamar a la API cuando la web se sirve desde OTRO
 * puerto/dominio (p. ej. el servidor de desarrollo de Python en el 5500).
 * Si la web la sirve el propio backend (http://localhost:8080/), no hace falta CORS.
 */
@Configuration
public class CorsConfig implements WebMvcConfigurer {

    private final String[] origenes;

    public CorsConfig(@Value("${app.cors.allowed-origins}") String[] origenes) {
        this.origenes = origenes;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        // Panel: necesita enviar la cookie de sesión y el token CSRF
        registry.addMapping("/api/panel/**")
                .allowedOrigins(origenes)
                .allowedMethods("GET", "POST", "PUT")
                .allowedHeaders("Content-Type", "X-XSRF-TOKEN")
                .allowCredentials(true);
        // API pública: sin cookies
        registry.addMapping("/api/**")
                .allowedOrigins(origenes)
                .allowedMethods("GET", "POST")
                .allowedHeaders("Content-Type", "Idempotency-Key");
    }
}
