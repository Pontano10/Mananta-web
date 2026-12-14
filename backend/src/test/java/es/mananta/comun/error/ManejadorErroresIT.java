package es.mananta.comun.error;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import es.mananta.PruebaIntegracion;

/** Formato uniforme de errores, usando el controlador de pruebas {@link ErroresDePruebaController}. */
@WithMockUser
class ManejadorErroresIT extends PruebaIntegracion {

    @Test
    void validacionDevuelve422ConLosCampos() throws Exception {
        mvc.perform(post("/api/prueba/errores/validacion").with(csrfReal())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.error").value("validacion"))
                .andExpect(jsonPath("$.campos[0].campo").value("nombre"));
    }

    /** Regresión: con un navegador o cliente en inglés el mensaje salía como «must not be blank». */
    @Test
    void mensajeDeValidacionEnEspanolAunqueSePidaIngles() throws Exception {
        mvc.perform(post("/api/prueba/errores/validacion").with(csrfReal())
                        .header("Accept-Language", "en-US")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.campos[0].mensaje").value("Este dato es obligatorio."));
    }

    @Test
    void cuerpoIlegibleDevuelve400() throws Exception {
        mvc.perform(post("/api/prueba/errores/validacion").with(csrfReal())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{no es json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("peticion_invalida"));
    }

    @Test
    void parametroDeTipoIncorrectoDevuelve400() throws Exception {
        mvc.perform(get("/api/prueba/errores/numero/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("peticion_invalida"));
    }

    @Test
    void restriccionEnParametroDevuelve422() throws Exception {
        mvc.perform(get("/api/prueba/errores/positivo").param("valor", "-1"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error").value("validacion"));
    }

    @Test
    void errorDeNegocioConservaSuCodigoYDetalle() throws Exception {
        mvc.perform(get("/api/prueba/errores/negocio"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("conflicto"))
                .andExpect(jsonPath("$.detail").value("El recibo ya está cobrado."));
    }

    @Test
    void errorDeNegocioSinDetalleUsaElMensajeDelCodigo() throws Exception {
        mvc.perform(get("/api/prueba/errores/no-encontrado"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("no_encontrado"))
                .andExpect(jsonPath("$.detail").value(CodigoError.NO_ENCONTRADO.mensaje()));
    }

    @Test
    void accesoDenegadoDevuelve403() throws Exception {
        mvc.perform(get("/api/prueba/errores/prohibido"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("sin_permiso"));
    }

    @Test
    void rutaInexistenteDevuelve404() throws Exception {
        mvc.perform(get("/api/no-existe"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("no_encontrado"));
    }

    @Test
    void metodoNoSoportadoDevuelve405() throws Exception {
        mvc.perform(post("/api/prueba/errores/negocio").with(csrfReal()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.error").value("metodo_no_permitido"));
    }

    @Test
    void errorInesperadoNoRevelaDetallesInternos() throws Exception {
        mvc.perform(get("/api/prueba/errores/inesperado"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("error_interno"))
                .andExpect(jsonPath("$.detail").value(CodigoError.ERROR_INTERNO.mensaje()));
    }

    /**
     * Token CSRF real (cookie {@code XSRF-TOKEN} + cabecera), como Angular. No se usa {@code csrf()} de
     * spring-security-test: sustituye el repositorio CSRF del filtro, que comparten todas las clases
     * de prueba del mismo contexto, y las siguientes se quedaban sin la cookie.
     */
    private RequestPostProcessor csrfReal() throws Exception {
        jakarta.servlet.http.Cookie cookie = mvc.perform(get("/api/no-existe")).andReturn().getResponse()
                .getCookie("XSRF-TOKEN");
        return peticion -> {
            peticion.setCookies(cookie);
            peticion.addHeader("X-XSRF-TOKEN", cookie.getValue());
            return peticion;
        };
    }
}
