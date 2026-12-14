package es.mananta.comun.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MvcResult;

import es.mananta.PruebaIntegracion;

/** Identificador de petición en la respuesta y en los logs, sin cabeceras ni parámetros. */
@ExtendWith(OutputCaptureExtension.class)
class FiltroPeticionIT extends PruebaIntegracion {

    @Test
    void conservaUnIdentificadorValidoDelProxy() throws Exception {
        MvcResult resultado = mvc.perform(get("/api/yo").header("X-Request-Id", "proxy-1234abcd")).andReturn();

        assertThat(resultado.getResponse().getHeader("X-Request-Id")).isEqualTo("proxy-1234abcd");
    }

    @Test
    void sinIdentificadorOConUnoNoValidoGeneraUnoNuevo() throws Exception {
        String generado = mvc.perform(get("/api/yo")).andReturn().getResponse().getHeader("X-Request-Id");
        String reemplazado = mvc.perform(get("/api/yo").header("X-Request-Id", "malo\r\nInyectado: sí"))
                .andReturn().getResponse().getHeader("X-Request-Id");
        String corto = mvc.perform(get("/api/yo").header("X-Request-Id", "abc"))
                .andReturn().getResponse().getHeader("X-Request-Id");

        assertThat(UUID.fromString(generado)).isNotNull();
        assertThat(UUID.fromString(reemplazado)).isNotNull();
        assertThat(UUID.fromString(corto)).isNotNull();
        assertThat(generado).isNotEqualTo(reemplazado);
    }

    @Test
    void elLogDeLaPeticionNoLlevaCabecerasNiParametros(CapturedOutput salida) throws Exception {
        String peticion = "log-" + UUID.randomUUID();

        mvc.perform(get("/api/yo")
                .param("dni", "12345678Z")
                .header("X-Request-Id", peticion)
                .header("Authorization", "Bearer token-secreto-de-prueba")
                .header("Cookie", "MANANTA_SESION=sesion-secreta-de-prueba"));

        assertThat(salida.getOut()).contains("GET /api/yo 401")
                .doesNotContain("token-secreto-de-prueba")
                .doesNotContain("sesion-secreta-de-prueba")
                .doesNotContain("12345678Z");
    }
}
