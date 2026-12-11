package es.mananta;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;

import es.mananta.comun.error.CodigoError;

/** En el perfil dev la documentación OpenAPI y Swagger UI son accesibles sin sesión. */
@ActiveProfiles("dev")
class DocumentacionApiDevIT extends PruebaIntegracion {

    @Test
    void publicaLaDocumentacionOpenApi() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Mananta web — API"));
    }

    @Test
    void publicaElCatalogoDeErrores() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.schemas.Problema.properties.error.enum.length()")
                        .value(CodigoError.values().length))
                .andExpect(jsonPath("$.components.schemas.Problema.properties.error.enum[0]")
                        .value(CodigoError.values()[0].codigo()))
                .andExpect(jsonPath("$.info.description").value(containsString("| `no_encontrado` | 404 |")))
                .andExpect(jsonPath("$.paths['/api/yo'].get.responses.default.content['application/problem+json']"
                        + ".schema.$ref").value("#/components/schemas/Problema"));
    }

    @Test
    void publicaSwaggerUi() throws Exception {
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }
}
