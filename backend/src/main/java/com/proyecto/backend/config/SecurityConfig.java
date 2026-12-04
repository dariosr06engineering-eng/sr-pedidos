package com.proyecto.backend.config;

import com.proyecto.backend.service.PersonalService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.core.userdetails.UserDetailsService;

import java.time.Clock;

/**
 * Seguridad de la aplicación.
 *
 * - Web pública y API de clientes (carta y pagos): abiertas, sin sesión. Los avisos de la pasarela
 *   de pago (/api/pagos/{pasarela}/aviso) se aceptan solo con su firma (lo comprueba la pasarela).
 * - Panel del personal (/api/panel/**): requiere iniciar sesión (cookie de sesión HttpOnly,
 *   SameSite=Strict) y protección CSRF en las peticiones que cambian datos.
 * - Cabeceras de seguridad en todas las respuestas (CSP, nosniff, anti-iframe, Referrer-Policy…).
 * - Límite de peticiones en pagos, consultas de pago y login.
 */
@Configuration
public class SecurityConfig {

    /**
     * Política de contenido: solo recursos propios (sin iframes, scripts ni estilos de terceros).
     */
    static final String CSP = String.join("; ",
            "default-src 'self'",
            "script-src 'self'",
            "style-src 'self'",
            "img-src 'self' data:",
            "font-src 'self'",
            "connect-src 'self'",
            "frame-src 'none'",
            "object-src 'none'",
            "base-uri 'self'",
            "form-action 'self'",
            "frame-ancestors 'none'");

    @Bean
    public PasswordEncoder passwordEncoder() {
        return Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    public AuthenticationManager authenticationManager(UserDetailsService personal, PasswordEncoder encoder) {
        DaoAuthenticationProvider proveedor = new DaoAuthenticationProvider(personal);
        proveedor.setPasswordEncoder(encoder);
        return new ProviderManager(proveedor);
    }

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    /** Token CSRF en la cookie XSRF-TOKEN (legible por el JS del panel). Se renueva al iniciar sesión. */
    @Bean
    public CsrfTokenRepository csrfTokenRepository() {
        return CookieCsrfTokenRepository.withHttpOnlyFalse();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, SecurityContextRepository contexto,
                                           CsrfTokenRepository csrfTokens, PersonalService personal, Clock clock,
                                           @Value("${app.limite.pedidos-por-minuto:10}") int pedidosPorMinuto,
                                           @Value("${app.limite.login-por-minuto:5}") int loginPorMinuto,
                                           @Value("${app.limite.consultas-pago-por-minuto:120}") int consultasPorMinuto,
                                           @Value("${app.limite.cuerpo-max-bytes:10000}") long cuerpoMaxBytes,
                                           @Value("${app.limite.aviso-max-bytes:262144}") long avisoMaxBytes) throws Exception {
        http
            .cors(Customizer.withDefaults())
            .securityContext(sc -> sc.securityContextRepository(contexto))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
            .authorizeHttpRequests(a -> a
                .requestMatchers("/api/panel/login", "/api/panel/sesion").permitAll()
                // Marcar como entregado (y cobrar al entregar): solo el administrador, no el semi-administrador
                .requestMatchers(HttpMethod.POST, "/api/panel/pedidos/*/entregar").hasRole(PersonalService.ROL_ADMIN)
                .requestMatchers("/api/panel/**").hasRole(PersonalService.ROL)
                .anyRequest().permitAll())
            // CSRF con cookie legible por JS (XSRF-TOKEN) + cabecera X-XSRF-TOKEN. La API pública de
            // pagos no usa sesión ni cookies, así que no lo necesita (los avisos de la pasarela van
            // firmados); el login va limitado por IP.
            .csrf(c -> c
                .csrfTokenRepository(csrfTokens)
                .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                .ignoringRequestMatchers("/api/pagos", "/api/pagos/*/aviso", "/api/panel/login"))
            .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
            .logout(l -> l
                .logoutUrl("/api/panel/logout")
                .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.OK))
                .deleteCookies("JSESSIONID"))
            .formLogin(f -> f.disable())
            .httpBasic(b -> b.disable())
            .headers(h -> h
                .contentSecurityPolicy(csp -> csp.policyDirectives(CSP))
                .frameOptions(f -> f.deny())
                .referrerPolicy(r -> r.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                .permissionsPolicyHeader(p -> p.policy("camera=(), microphone=(), geolocation=(), payment=()")))
            // Primero el límite de peticiones y el de tamaño, antes de leer nada del cuerpo
            .addFilterBefore(new LimitePeticionesFilter(pedidosPorMinuto, loginPorMinuto, consultasPorMinuto, clock), CsrfFilter.class)
            .addFilterBefore(new LimiteTamanoFilter(cuerpoMaxBytes, avisoMaxBytes), CsrfFilter.class)
            // Cierra la sesión del panel si su cuenta ya no está activa
            .addFilterBefore(new CuentaActivaFilter(personal), AnonymousAuthenticationFilter.class);
        return http.build();
    }
}
