package com.proyecto.backend.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * El backend también sirve la web (carpeta frontend/, ver spring.web.resources.static-locations).
 * Así web, panel y API comparten origen: http://localhost:8080/
 *
 * "/" y "/panel" muestran la página directamente (forward), sin cambiar la dirección que ve el
 * cliente. Las rutas relativas de los HTML ("../static/...") funcionan igual desde ahí.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/").setViewName("forward:/templates/index.html");
        registry.addViewController("/panel").setViewName("forward:/panel/index.html");
        registry.addViewController("/panel/").setViewName("forward:/panel/index.html");
    }
}
