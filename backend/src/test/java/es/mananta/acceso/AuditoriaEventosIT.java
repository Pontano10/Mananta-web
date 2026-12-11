package es.mananta.acceso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import es.mananta.DatosPrueba;
import es.mananta.Navegador;
import es.mananta.PruebaIntegracion;
import es.mananta.ServidorOidcSimulado.Persona;

/** Eventos que se auditan desde S06: login, salida, cambio de entidad y accesos denegados. */
class AuditoriaEventosIT extends PruebaIntegracion {

    @Autowired
    JdbcTemplate jdbc;

    DatosPrueba datos;
    UUID corporacion;
    UUID cofradia;
    Navegador navegador;

    @BeforeEach
    void preparar() {
        datos = new DatosPrueba(jdbc);
        corporacion = datos.corporacion("Corporación de prueba");
        cofradia = datos.cofradia("Cofradía de prueba");
        navegador = new Navegador(mvc, AUTH);
    }

    @Test
    void loginCambioDeEntidadYSalidaQuedanAuditados() throws Exception {
        Persona luis = Persona.nueva("Luis", "hermano");
        UUID usuario = datos.usuarioEn(luis, corporacion, cofradia);

        navegador.entrar(luis);
        assertThat(eventos(usuario, "LOGIN")).singleElement()
                .satisfies(fila -> assertThat(fila).containsEntry("resultado", "EXITO").containsEntry("recurso", "sesion"));

        cambiarA(corporacion);
        cambiarA(cofradia);
        List<Map<String, Object>> cambios = eventos(usuario, "CAMBIO_ENTIDAD");
        assertThat(cambios).hasSize(2);
        assertThat(cambios.get(1).get("entidad_id")).isEqualTo(cofradia);
        assertThat(cambios.get(1).get("recurso_id")).isEqualTo(cofradia.toString());
        assertThat(cambios.get(1).get("detalle").toString()).contains(corporacion.toString());
        assertThat(cambios.get(1).get("ip")).isEqualTo("127.0.0.1");
        assertThat(cambios.get(1).get("peticion")).isNotNull();

        navegador.hacerConCsrf(post("/api/salir"));
        assertThat(eventos(usuario, "LOGOUT")).singleElement()
                .satisfies(fila -> assertThat(fila).containsEntry("resultado", "EXITO"));
    }

    @Test
    void cambiarAUnaEntidadAjenaOSuspendidaQuedaDenegado() throws Exception {
        Persona marta = Persona.nueva("Marta", "hermano");
        UUID usuario = datos.usuarioEn(marta, corporacion);
        UUID ajena = datos.corporacion("Ajena");
        navegador.entrar(marta);

        assertThat(cambiarA(ajena)).isEqualTo(404);
        datos.estadoEntidad(corporacion, "SUSPENDIDA");
        assertThat(cambiarA(corporacion)).isEqualTo(403);

        List<Map<String, Object>> denegados = eventos(usuario, "CAMBIO_ENTIDAD");
        assertThat(denegados).extracting(fila -> fila.get("resultado")).containsOnly("DENEGADO");
        assertThat(denegados).extracting(fila -> fila.get("recurso_id"))
                .containsExactly(ajena.toString(), corporacion.toString());
        assertThat(denegados.get(0).get("detalle").toString()).contains("sin_membresia");
        assertThat(denegados.get(1).get("detalle").toString()).contains("entidad_suspendida");
    }

    @Test
    void unUsuarioBloqueadoQueIntentaEntrarQuedaDenegado() throws Exception {
        Persona bea = Persona.nueva("Bea", "hermano");
        UUID usuario = datos.usuario(bea);
        jdbc.update("UPDATE usuario SET estado = 'BLOQUEADO' WHERE id = ?", usuario);

        navegador.entrar(bea);

        assertThat(eventos(usuario, "LOGIN")).singleElement().satisfies(fila -> {
            assertThat(fila).containsEntry("resultado", "DENEGADO");
            assertThat(fila.get("detalle").toString()).contains("usuario_bloqueado");
        });
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM auditoria WHERE accion = 'LOGIN' AND detalle->>'motivo' = 'usuario_bloqueado' "
                        + "AND usuario_id IS NULL", Integer.class)).isZero();
    }

    @Test
    void unLoginQueFallaEnElCallbackQuedaComoError() throws Exception {
        Map<String, String> parametros = navegador.iniciar();
        String peticion = "fallo-login-" + UUID.randomUUID();

        navegador.hacer(get("/login/oauth2/code/auth").header("X-Request-Id", peticion)
                .param("code", "codigo-inventado").param("state", parametros.get("state")));

        Map<String, Object> fila = jdbc.queryForMap("SELECT * FROM auditoria WHERE peticion = ?", peticion);
        assertThat(fila).containsEntry("accion", "LOGIN").containsEntry("resultado", "ERROR");
        assertThat(fila.get("usuario_id")).isNull();
    }

    @Test
    void elAccesoCruzadoYElPermisoDenegadoQuedanAuditadosSinDatosPersonales() throws Exception {
        Persona sara = Persona.nueva("Sara", "hermano");
        UUID usuario = datos.usuarioEn(sara, corporacion);
        navegador.entrar(sara);
        String cruzado = "cruzado-" + UUID.randomUUID();
        String prohibido = "prohibido-" + UUID.randomUUID();

        int estadoCruzado = navegador.hacer(get("/api/prueba/errores/acceso-cruzado").header("X-Request-Id", cruzado))
                .getResponse().getStatus();
        int estadoProhibido = navegador.hacer(get("/api/prueba/errores/prohibido").header("X-Request-Id", prohibido))
                .getResponse().getStatus();

        assertThat(estadoCruzado).isEqualTo(404);
        assertThat(estadoProhibido).isEqualTo(403);
        Map<String, Object> filaCruzado = jdbc.queryForMap("SELECT * FROM auditoria WHERE peticion = ?", cruzado);
        assertThat(filaCruzado).containsEntry("accion", "ACCESO_CRUZADO").containsEntry("recurso", "nota")
                .containsEntry("resultado", "DENEGADO").containsEntry("usuario_id", usuario)
                .containsEntry("entidad_id", corporacion);
        assertThat(filaCruzado.get("detalle").toString()).contains("\"operacion\": \"leer\"")
                .contains("/api/prueba/errores/acceso-cruzado").doesNotContain("Sara");
        Map<String, Object> filaProhibido = jdbc.queryForMap("SELECT * FROM auditoria WHERE peticion = ?", prohibido);
        assertThat(filaProhibido).containsEntry("accion", "ACCESO_DENEGADO").containsEntry("usuario_id", usuario);
    }

    private int cambiarA(UUID entidad) throws Exception {
        return navegador.hacerConCsrf(put("/api/yo/entidad-activa").contentType(MediaType.APPLICATION_JSON)
                .content("{\"entidadId\":\"" + entidad + "\"}")).getResponse().getStatus();
    }

    private List<Map<String, Object>> eventos(UUID usuario, String accion) {
        return jdbc.queryForList("SELECT * FROM auditoria WHERE usuario_id = ? AND accion = ? ORDER BY instante",
                usuario, accion);
    }
}
