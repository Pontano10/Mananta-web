package es.mananta.comun.registro;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.test.context.support.WithMockUser;

import es.mananta.PruebaIntegracion;

/** Identificador de petición y línea de log por petición, sin cabeceras ni cuerpos (S06). */
@ExtendWith(OutputCaptureExtension.class)
class RegistroPeticionesIT extends PruebaIntegracion {

    @Test
    void cadaRespuestaLlevaSuIdentificador() throws Exception {
        String una = mvc.perform(get("/actuator/health")).andReturn().getResponse().getHeader("X-Request-Id");
        String otra = mvc.perform(get("/actuator/health")).andReturn().getResponse().getHeader("X-Request-Id");

        assertThat(una).isNotBlank().isNotEqualTo(otra);
    }

    @Test
    void respetaElIdentificadorDelProxySiEsValidoYLoSustituyeSiNo() throws Exception {
        mvc.perform(get("/actuator/health").header("X-Request-Id", "proxy-1234abcd"))
                .andExpect(header().string("X-Request-Id", "proxy-1234abcd"));

        String sustituido = mvc.perform(get("/actuator/health").header("X-Request-Id", "malo\nINFO falso"))
                .andReturn().getResponse().getHeader("X-Request-Id");
        assertThat(sustituido).doesNotContain("malo").hasSize(36);
    }

    @Test
    @WithMockUser
    void unErrorInternoDevuelveElIdentificadorParaSoporte() throws Exception {
        mvc.perform(get("/api/prueba/errores/inesperado").header("X-Request-Id", "soporte-12345678"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("error_interno"))
                .andExpect(jsonPath("$.peticion").value("soporte-12345678"));
    }

    @Test
    void registraUnaLineaPorPeticionSinCabecerasNiConsulta(CapturedOutput salida) throws Exception {
        mvc.perform(get("/api/yo").queryParam("dni", "12345678Z")
                .header("X-Request-Id", "linea-12345678")
                .header("Authorization", "Bearer secreto-de-prueba")
                .header("Cookie", "MANANTA_SESION=valor-de-prueba"));

        assertThat(salida.getOut()).contains("GET /api/yo 401")
                .doesNotContain("12345678Z")
                .doesNotContain("secreto-de-prueba")
                .doesNotContain("valor-de-prueba");
    }
}
