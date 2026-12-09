package es.mananta.comun.seguridad;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;

import es.mananta.comun.error.CodigoError;
import es.mananta.comun.error.Problemas;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Seguridad base: todo se deniega salvo lo declarado aquí. El login con auth-server (BFF) llega en
 * el slice S04; hasta entonces solo son públicos el estado de salud y, si están activos, los
 * documentos de la API.
 */
@Configuration
public class SeguridadConfig {

    private static final String[] RUTAS_DOCUMENTACION = {
        "/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**"
    };

    @Bean
    SecurityFilterChain cadenaSeguridad(
            HttpSecurity http,
            JsonMapper json,
            @Value("${springdoc.api-docs.enabled:false}") boolean documentacionActiva) throws Exception {

        http.authorizeHttpRequests(peticiones -> {
            peticiones.requestMatchers("/actuator/health", "/actuator/health/**").permitAll();
            if (documentacionActiva) {
                peticiones.requestMatchers(RUTAS_DOCUMENTACION).permitAll();
            }
            peticiones.anyRequest().authenticated();
        });
        http.httpBasic(AbstractHttpConfigurer::disable);
        http.formLogin(AbstractHttpConfigurer::disable);
        http.logout(AbstractHttpConfigurer::disable);
        http.exceptionHandling(errores -> errores
                .authenticationEntryPoint((peticion, respuesta, e) ->
                        escribir(respuesta, json, Problemas.de(CodigoError.NO_AUTENTICADO)))
                .accessDeniedHandler((peticion, respuesta, e) ->
                        escribir(respuesta, json, Problemas.de(CodigoError.SIN_PERMISO))));
        return http.build();
    }

    /** Escribe el problema con el mismo formato que los controladores (propiedades al primer nivel). */
    private static void escribir(HttpServletResponse respuesta, JsonMapper json, ProblemDetail problema)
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
