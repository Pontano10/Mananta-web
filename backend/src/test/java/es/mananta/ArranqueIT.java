package es.mananta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

class ArranqueIT extends PruebaIntegracion {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void arrancaContraPostgres18YAplicaLasMigraciones() {
        String version = jdbc.queryForObject("SHOW server_version", String.class);
        assertThat(version).startsWith("18");

        Integer aplicadas = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success", Integer.class);
        assertThat(aplicadas).isPositive();

        Integer tablaShedlock = jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_name = 'shedlock'", Integer.class);
        assertThat(tablaShedlock).isEqualTo(1);
    }

    @Test
    void elEstadoDeSaludEsPublico() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void cualquierOtraRutaExigeSesionYRespondeConProblemDetail() throws Exception {
        mvc.perform(get("/api/cualquier-cosa"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.error").value("no_autenticado"))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void losEndpointsDeActuatorNoPublicosEstanCerrados() throws Exception {
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/info")).andExpect(status().isUnauthorized());
    }

    @Test
    void laDocumentacionDeLaApiNoSePublicaFueraDeDev() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isUnauthorized());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isUnauthorized());
    }

    @Test
    void unPostSinSesionNoSeProcesa() throws Exception {
        mvc.perform(post("/api/cualquier-cosa")).andExpect(status().is4xxClientError());
    }
}
