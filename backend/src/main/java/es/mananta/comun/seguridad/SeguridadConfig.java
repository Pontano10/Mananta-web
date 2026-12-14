package es.mananta.comun.seguridad;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;

import es.mananta.comun.auditoria.Auditor;
import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.ManejadorErrores;
import es.mananta.comun.error.Problemas;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Seguridad base: todo se deniega salvo lo declarado aquí o por un {@link AjusteSeguridad} de un
 * módulo (el login con auth-server lo aporta {@code acceso}). Son públicos el estado de salud y, si
 * están activos, los documentos de la API. {@code /api/plataforma/**} exige el rol de SuperAdmin.
 */
@Configuration
@EnableMethodSecurity
public class SeguridadConfig {

    /** Cookie del token CSRF; Angular la lee y la devuelve en la cabecera {@code X-XSRF-TOKEN}. */
    public static final String COOKIE_CSRF = "XSRF-TOKEN";

    private static final String[] RUTAS_DOCUMENTACION = {
        "/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**"
    };

    @Bean
    SecurityFilterChain cadenaSeguridad(
            HttpSecurity http,
            JsonMapper json,
            ObjectProvider<AjusteSeguridad> ajustes,
            ObjectProvider<Auditor> auditor,
            @Value("${springdoc.api-docs.enabled:false}") boolean documentacionActiva) throws Exception {

        // CSRF con token sincronizado en cookie legible por Angular (ADR-0002). spa() acepta el valor
        // en claro de la cabecera, que es lo que envía Angular.
        http.csrf(csrf -> csrf.spa().csrfTokenRepository(repositorioCsrf()));
        // Emite la cookie en cada respuesta para que el primer POST de la SPA ya la tenga.
        http.addFilterAfter(new CargaTokenCsrf(), CsrfFilter.class);

        for (AjusteSeguridad ajuste : ajustes.orderedStream().toList()) {
            ajuste.aplicar(http);
        }

        http.authorizeHttpRequests(peticiones -> {
            peticiones.requestMatchers("/actuator/health", "/actuator/health/**").permitAll();
            if (documentacionActiva) {
                peticiones.requestMatchers(RUTAS_DOCUMENTACION).permitAll();
            }
            // API de plataforma: solo el SuperAdmin (además de @SoloSuperAdmin en cada controlador).
            peticiones.requestMatchers("/api/plataforma/**").hasRole(SoloSuperAdmin.ROL);
            peticiones.anyRequest().authenticated();
        });
        http.httpBasic(AbstractHttpConfigurer::disable);
        http.formLogin(AbstractHttpConfigurer::disable);
        http.exceptionHandling(errores -> errores
                .authenticationEntryPoint((peticion, respuesta, e) ->
                        escribir(respuesta, json, Problemas.de(CodigoError.NO_AUTENTICADO)))
                .accessDeniedHandler((peticion, respuesta, e) -> {
                    if (e instanceof CsrfException) {
                        escribir(respuesta, json, Problemas.de(CodigoError.CSRF_INVALIDO));
                        return;
                    }
                    ManejadorErrores.auditarSinPermiso(auditor.getObject(), peticion);
                    escribir(respuesta, json, Problemas.de(CodigoError.SIN_PERMISO));
                }));
        return http.build();
    }

    private static CookieCsrfTokenRepository repositorioCsrf() {
        CookieCsrfTokenRepository repositorio = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repositorio.setCookieName(COOKIE_CSRF);
        repositorio.setCookiePath("/");
        repositorio.setCookieCustomizer(cookie -> cookie.sameSite("Lax"));
        return repositorio;
    }

    /** Escribe el problema con el mismo formato que los controladores (propiedades al primer nivel). */
    public static void escribir(HttpServletResponse respuesta, JsonMapper json, ProblemDetail problema)
            throws IOException {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        if (problema.getType() != null) {
            cuerpo.put("type", problema.getType().toString());
        }
        cuerpo.put("title", problema.getTitle());
        cuerpo.put("status", problema.getStatus());
        cuerpo.put("detail", problema.getDetail());
        if (problema.getProperties() != null) {
            cuerpo.putAll(problema.getProperties());
        }
        respuesta.setStatus(problema.getStatus());
        respuesta.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(respuesta.getOutputStream(), cuerpo);
    }
}
