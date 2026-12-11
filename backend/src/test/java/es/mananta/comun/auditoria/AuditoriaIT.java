package es.mananta.comun.auditoria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MvcResult;

import es.mananta.DatosPrueba;
import es.mananta.Navegador;
import es.mananta.PruebaIntegracion;
import es.mananta.ServidorOidcSimulado.Persona;
import es.mananta.comun.multientidad.ContextoEntidad;

/** Registro de auditoría: solo inserción, sin datos personales y con los eventos de seguridad de S06. */
class AuditoriaIT extends PruebaIntegracion {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    Auditor auditor;

    @Autowired
    RepositorioAuditoria registros;

    DatosPrueba datos;
    UUID corporacion;
    UUID cofradia;

    @BeforeEach
    void preparar() {
        datos = new DatosPrueba(jdbc);
        corporacion = datos.corporacion("Corporación auditada");
        cofradia = datos.cofradia("Cofradía auditada");
    }

    // --- Inmutabilidad -------------------------------------------------------------------------

    @Test
    void laTablaSoloAdmiteInserciones() {
        ContextoEntidad.ejecutarPara(corporacion, () -> {
            auditor.registrar("prueba.inmutable", "prueba", "1", Map.of());
            return null;
        });

        assertThatThrownBy(() -> jdbc.update("UPDATE auditoria SET accion = 'otra' WHERE entidad_id = ?", corporacion))
                .isInstanceOf(DataAccessException.class).hasStackTraceContaining("solo admite inserciones");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM auditoria WHERE entidad_id = ?", corporacion))
                .isInstanceOf(DataAccessException.class).hasStackTraceContaining("solo admite inserciones");
        assertThatThrownBy(() -> jdbc.execute("TRUNCATE auditoria"))
                .isInstanceOf(DataAccessException.class).hasStackTraceContaining("solo admite inserciones");
        assertThat(registros.ultimosDeEntidad(corporacion, 10)).extracting(RegistroAuditoria::accion)
                .containsExactly("prueba.inmutable");
    }

    @Test
    void elRepositorioNoOfreceModificarNiBorrar() {
        List<String> metodos = Arrays.stream(RepositorioAuditoria.class.getDeclaredMethods())
                .map(Method::getName).map(String::toLowerCase).toList();

        assertThat(metodos).noneMatch(m -> m.contains("update") || m.contains("delete") || m.contains("borr")
                || m.contains("modific") || m.contains("actualiz"));
    }

    // --- Contenido de cada registro ------------------------------------------------------------

    @Test
    void registrarTomaLaEntidadActivaYGuardaElDetalle() {
        UUID recurso = UUID.randomUUID();
        ContextoEntidad.ejecutarPara(corporacion, () -> {
            auditor.registrar("recibo.anular", "recibo", recurso,
                    Map.of("motivo", "duplicado", "importe", 12.5, "remesa", true, "resultado",
                            ResultadoAuditoria.EXITO));
            return null;
        });

        RegistroAuditoria registro = registros.ultimosDeEntidad(corporacion, 1).getFirst();
        assertThat(registro.id()).isNotNull();
        assertThat(registro.instante()).isNotNull();
        assertThat(registro.entidadId()).isEqualTo(corporacion);
        assertThat(registro.accion()).isEqualTo("recibo.anular");
        assertThat(registro.recurso()).isEqualTo("recibo");
        assertThat(registro.recursoId()).isEqualTo(recurso.toString());
        assertThat(registro.resultado()).isEqualTo(ResultadoAuditoria.EXITO);
        assertThat(registro.detalle()).containsEntry("motivo", "duplicado").containsEntry("remesa", true)
                .containsEntry("resultado", "EXITO");
    }

    @Test
    void elDetalleSoloAdmiteValoresSimplesYClavesValidas() {
        ContextoEntidad.ejecutarPara(corporacion, () -> {
            assertThatThrownBy(() -> auditor.registrar("prueba.detalle", "prueba", null,
                    Map.of("persona", new Object()))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> auditor.registrar("prueba.detalle", "prueba", null,
                    Map.of("lista", List.of("a")))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> auditor.registrar("prueba.detalle", "prueba", null,
                    Map.of("Clave Mala", "x"))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> auditor.registrar("Acción no válida", "prueba", null, Map.of()))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> auditor.registrar("prueba.detalle", " ", null, Map.of()))
                    .isInstanceOf(IllegalArgumentException.class);
            return null;
        });

        assertThat(registros.ultimosDeEntidad(corporacion, 10)).isEmpty();
    }

    @Test
    void losTextosLargosSeRecortan() {
        Map<String, Object> detalle = new HashMap<>();
        detalle.put("nota", "x".repeat(500));
        detalle.put("vacio", null);
        ContextoEntidad.ejecutarPara(corporacion, () -> {
            auditor.registrar("prueba.recorte", "prueba", "y".repeat(300), detalle);
            return null;
        });

        RegistroAuditoria registro = registros.ultimosDeEntidad(corporacion, 1).getFirst();
        assertThat(registro.recursoId()).hasSize(100);
        assertThat((String) registro.detalle().get("nota")).hasSize(200);
        assertThat(registro.detalle()).containsEntry("vacio", null);
    }

    // --- Eventos de sesión ---------------------------------------------------------------------

    @Test
    void elLoginElCambioDeEntidadYLaSalidaQuedanRegistrados() throws Exception {
        Persona persona = Persona.nueva("Persona auditada", "hermano");
        UUID usuario = datos.usuarioEn(persona, corporacion, cofradia);
        Navegador navegador = new Navegador(mvc, AUTH);

        navegador.entrar(persona);
        MvcResult cambio = navegador.hacerConCsrf(put("/api/yo/entidad-activa")
                .contentType(MediaType.APPLICATION_JSON).content("{\"entidadId\": \"" + cofradia + "\"}"));
        assertThat(cambio.getResponse().getStatus()).isEqualTo(200);
        MvcResult salida = navegador.hacerConCsrf(post("/api/salir"));
        assertThat(salida.getResponse().getStatus()).isEqualTo(200);

        List<RegistroAuditoria> suyos = registros.ultimosDeUsuario(usuario, 10).reversed();
        assertThat(suyos).extracting(RegistroAuditoria::accion)
                .containsExactly("sesion.entrar", "entidad.cambiar", "sesion.salir");
        assertThat(suyos).allSatisfy(r -> {
            assertThat(r.resultado()).isEqualTo(ResultadoAuditoria.EXITO);
            assertThat(r.ip()).isEqualTo("127.0.0.1");
            assertThat(r.detalle()).containsKey("peticion");
            // Ni el correo ni el nombre de la persona: solo identificadores.
            assertThat(r.detalle().toString()).doesNotContain(persona.email()).doesNotContain(persona.nombre());
        });
        assertThat(suyos.get(0).entidadId()).isNull();
        assertThat(suyos.get(1).entidadId()).isEqualTo(cofradia);
        assertThat(suyos.get(1).detalle()).containsEntry("entidadAnterior", null);
        assertThat(suyos.get(2).entidadId()).isEqualTo(cofradia);
    }

    @Test
    void unLoginDeUsuarioBloqueadoQuedaDenegado() throws Exception {
        Persona persona = Persona.nueva("Persona bloqueada", "hermano");
        UUID usuario = datos.usuarioEn(persona, corporacion);
        jdbc.update("UPDATE usuario SET estado = 'BLOQUEADO' WHERE id = ?", usuario);

        new Navegador(mvc, AUTH).entrar(persona);

        RegistroAuditoria registro = registros.ultimosDeUsuario(usuario, 1).getFirst();
        assertThat(registro.accion()).isEqualTo("sesion.entrar");
        assertThat(registro.resultado()).isEqualTo(ResultadoAuditoria.DENEGADO);
        assertThat(registro.detalle()).containsEntry("motivo", "usuario_bloqueado");
    }

    @Test
    void unaPeticionSinTokenCsrfNoSeAudita() throws Exception {
        Persona persona = Persona.nueva("Sin CSRF", "hermano");
        UUID usuario = datos.usuarioEn(persona, corporacion);
        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(persona);

        assertThat(navegador.hacer(post("/api/salir")).getResponse().getStatus()).isEqualTo(403);

        assertThat(registros.ultimosDeUsuario(usuario, 10)).extracting(RegistroAuditoria::accion)
                .containsExactly("sesion.entrar");
    }

    // --- Accesos rechazados --------------------------------------------------------------------

    @Test
    @WithMockUser
    void unAccesoSinPermisoQuedaDenegadoConLaRutaSinParametros() throws Exception {
        String peticion = "prueba-" + UUID.randomUUID();

        mvc.perform(get("/api/prueba/errores/prohibido").param("dni", "12345678Z").header("X-Request-Id", peticion));

        RegistroAuditoria registro = dePeticion(peticion);
        assertThat(registro.accion()).isEqualTo("acceso.denegado");
        assertThat(registro.recurso()).isEqualTo("endpoint");
        assertThat(registro.resultado()).isEqualTo(ResultadoAuditoria.DENEGADO);
        assertThat(registro.detalle()).containsEntry("metodo", "GET")
                .containsEntry("ruta", "/api/prueba/errores/prohibido");
        assertThat(registro.detalle().toString()).doesNotContain("12345678Z");
    }

    @Test
    @WithMockUser
    void unAccesoCruzadoQuedaDenegadoConLaEntidadDelDato() throws Exception {
        for (String ruta : List.of("/api/prueba/errores/acceso-cruzado",
                "/api/prueba/errores/acceso-cruzado-envuelto")) {
            String peticion = "prueba-" + UUID.randomUUID();

            MvcResult resultado = mvc.perform(get(ruta).header("X-Request-Id", peticion)).andReturn();

            assertThat(resultado.getResponse().getStatus()).isEqualTo(404);
            RegistroAuditoria registro = dePeticion(peticion);
            assertThat(registro.accion()).isEqualTo("acceso.cruzado");
            assertThat(registro.recurso()).isEqualTo("Nota");
            assertThat(registro.resultado()).isEqualTo(ResultadoAuditoria.DENEGADO);
            assertThat(registro.detalle()).containsEntry("entidadDelDato", "00000000-0000-7000-8000-00000000abcd")
                    .containsKey("operacion");
        }
    }

    private RegistroAuditoria dePeticion(String peticion) {
        List<RegistroAuditoria> encontrados = registros.dePeticion(peticion);
        assertThat(encontrados).as("registros de la petición %s", peticion).hasSize(1);
        return encontrados.getFirst();
    }
}
