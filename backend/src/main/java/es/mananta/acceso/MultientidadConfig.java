package es.mananta.acceso;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

import es.mananta.comun.seguridad.AjusteSeguridad;
import tools.jackson.databind.json.JsonMapper;

/**
 * Añade a la cadena de seguridad el filtro que abre el contexto de entidad. Va después de la
 * autorización: solo corre en peticiones ya autenticadas. No es un bean para que Spring Boot no lo
 * registre además como filtro de servlet.
 */
@Configuration
class MultientidadConfig {

    @Bean
    @Order(1)
    AjusteSeguridad contextoEntidad(UsuarioService usuarios, MembresiaService membresias, JsonMapper json) {
        FiltroContextoEntidad filtro = new FiltroContextoEntidad(usuarios, membresias, json);
        return http -> http.addFilterAfter(filtro, AuthorizationFilter.class);
    }
}
