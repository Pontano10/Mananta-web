package es.mananta.acceso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Matriz de permisos y perfiles personalizados (S12, ADR-0004). */
class MatrizPermisosIT extends PruebaAccesoCruzado {

    private static final String PERMISOS = "/api/entidad/permisos";
    private static final String CARGOS = "/api/entidad/cargos";
    private static final String PERSONALIZADOS = "/api/entidad/perfiles-personalizados";
    private static final String TESORERIA = "/api/tesoreria/prueba";

    @BeforeEach
    void administradores() {
        datos.perfil(usuarioDe(deA), entidadA, "ADMINISTRADOR");
        datos.perfil(usuarioDe(deB), entidadB, "ADMINISTRADOR");
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void unCargoConVerEnTesoreriaVeTesoreriaSinPoderModificarla() throws Exception {
        String cargo = id(deA.hacerConCsrf(json(post(CARGOS), "{\"nombre\": \"Contador\"}")));
        MvcResult guardado = guardarFila(deA, cargo, "{\"TESORERIA\": \"VER\", \"CENSO\": \"NINGUNO\"}");
        assertThat(guardado.getResponse().getStatus()).isEqualTo(200);
        assertThat((Map<String, String>) JsonPath.read(guardado.getResponse().getContentAsString(), "$.permisos"))
                .containsExactlyEntriesOf(Map.of("TESORERIA", "VER"));

        Navegador contador = personaDeA(codigoDe(cargo));

        assertThat((List<String>) JsonPath.read(yo(contador), "$.permisos")).containsExactly("TESORERIA:VER");
        assertThat(contador.hacer(get(TESORERIA)).getResponse().getStatus()).isEqualTo(200);
        assertThat(contador.hacerConCsrf(post(TESORERIA)).getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void losPermisosDeVariosPerfilesSeSumanYGanaElMasAlto() throws Exception {
        String uno = id(deA.hacerConCsrf(json(post(CARGOS), "{\"nombre\": \"Uno\"}")));
        String dos = id(deA.hacerConCsrf(json(post(PERSONALIZADOS), "{\"nombre\": \"Dos\"}")));
        guardarFila(deA, uno, "{\"TESORERIA\": \"VER\", \"CENSO\": \"VER\"}");
        guardarFila(deA, dos, "{\"TESORERIA\": \"EDITAR\", \"TABLON\": \"VER\"}");
        Persona persona = Persona.nueva("Persona con dos perfiles", "hermano");
        UUID usuario = datos.usuarioEn(persona, entidadA);
        datos.perfil(usuario, entidadA, codigoDe(uno));
        datos.perfil(usuario, entidadA, codigoDe(dos));

        Navegador navegador = entrar(persona, entidadA);

        assertThat((List<String>) JsonPath.read(yo(navegador), "$.permisos"))
                .containsExactlyInAnyOrder("TESORERIA:EDITAR", "CENSO:VER", "TABLON:VER");
        assertThat(navegador.hacerConCsrf(post(TESORERIA)).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void unCambioDeLaMatrizSeAplicaEnLaSiguientePeticion() throws Exception {
        String cargo = id(deA.hacerConCsrf(json(post(CARGOS), "{\"nombre\": \"Cambiante\"}")));
        guardarFila(deA, cargo, "{\"TESORERIA\": \"EDITAR\"}");
        Navegador persona = personaDeA(codigoDe(cargo));
        assertThat(persona.hacerConCsrf(post(TESORERIA)).getResponse().getStatus()).isEqualTo(200);

        guardarFila(deA, cargo, "{}");

        assertThat(persona.hacer(get(TESORERIA)).getResponse().getStatus()).isEqualTo(403);
        assertThat((List<String>) JsonPath.read(yo(persona), "$.permisos")).isEmpty();
    }

    // --- Matriz ----------------------------------------------------------------------------------

    @Test
    void laMatrizTraeModulosYPerfilesConLosFijosMarcados() throws Exception {
        datos.perfil(usuarioDe(deA), entidadA, "PRESIDENCIA");
        id(deA.hacerConCsrf(json(post(PERSONALIZADOS), "{\"nombre\": \"Archivero\"}")));

        MvcResult matriz = deA.hacer(get(PERMISOS));

        assertThat(matriz.getResponse().getStatus()).isEqualTo(200);
        String cuerpo = matriz.getResponse().getContentAsString();
        assertThat((List<String>) JsonPath.read(cuerpo, "$.modulos")).hasSize(11).startsWith("CONFIGURACION", "ACCESOS")
                .contains("TESORERIA", "RESERVAS");
        List<String> tipos = JsonPath.read(cuerpo, "$.perfiles[*].tipo");
        assertThat(tipos).isSortedAccordingTo(String::compareTo).last().isEqualTo("PERSONALIZADO");
        assertThat((List<String>) JsonPath.read(cuerpo, "$.perfiles[?(@.codigo == 'ADMINISTRADOR')].fijos[*]"))
                .containsExactlyInAnyOrder("CONFIGURACION", "ACCESOS");
        assertThat((List<Object>) JsonPath.read(cuerpo, "$.perfiles[?(@.codigo == 'PRESIDENCIA')].fijos[*]")).isEmpty();
    }

    @Test
    void elPermisoFijoDelAdministradorNoSePuedeQuitar() throws Exception {
        String administrador = idPerfil(entidadA, "ADMINISTRADOR");

        MvcResult sinAccesos = guardarFila(deA, administrador, "{\"CONFIGURACION\": \"EDITAR\", \"ACCESOS\": \"VER\"}");

        assertThat(sinAccesos.getResponse().getStatus()).isEqualTo(422);
        assertThat(error(sinAccesos)).isEqualTo("validacion");
        // El resto de su fila sí se configura.
        MvcResult soloFijos = guardarFila(deA, administrador, "{\"CONFIGURACION\": \"EDITAR\", \"ACCESOS\": \"EDITAR\"}");
        assertThat(soloFijos.getResponse().getStatus()).isEqualTo(200);
        assertThat(deA.hacer(get(PERMISOS)).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void modulosYNivelesDesconocidosSeRechazan() throws Exception {
        String cargo = id(deA.hacerConCsrf(json(post(CARGOS), "{\"nombre\": \"Raro\"}")));

        assertThat(error(guardarFila(deA, cargo, "{\"COCINA\": \"VER\"}"))).isEqualTo("validacion");
        assertThat(error(guardarFila(deA, cargo, "{\"TESORERIA\": \"TODO\"}"))).isEqualTo("validacion");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM permiso_perfil WHERE perfil_id = ?", Long.class,
                UUID.fromString(cargo))).isZero();
    }

    @Test
    void cadaCambioQuedaAuditadoConLaFilaAnteriorYLaNueva() throws Exception {
        String cargo = id(deA.hacerConCsrf(json(post(CARGOS), "{\"nombre\": \"Auditado\"}")));
        guardarFila(deA, cargo, "{\"TESORERIA\": \"VER\"}");
        guardarFila(deA, cargo, "{\"TESORERIA\": \"EDITAR\"}");
        guardarFila(deA, cargo, "{\"TESORERIA\": \"EDITAR\"}");

        List<String> detalles = jdbc.queryForList("""
                SELECT detalle::text FROM auditoria WHERE entidad_id = ? AND accion = 'permisos.cambiar'
                AND recurso_id = ? ORDER BY instante, id""", String.class, entidadA, cargo);
        assertThat(detalles).hasSize(2);
        assertThat(detalles.get(1)).contains("TESORERIA:VER").contains("TESORERIA:EDITAR");
    }

    // --- Perfiles personalizados -----------------------------------------------------------------

    @Test
    void elAdministradorCreaRenombraOrdenaYBorraPerfilesPersonalizados() throws Exception {
        String primero = id(deA.hacerConCsrf(json(post(PERSONALIZADOS), "{\"nombre\": \"Archivero\"}")));
        String segundo = id(deA.hacerConCsrf(json(post(PERSONALIZADOS), "{\"nombre\": \"Cronista\"}")));
        guardarFila(deA, primero, "{\"DOCUMENTOS\": \"EDITAR\"}");

        assertThat(deA.hacerConCsrf(json(put(PERSONALIZADOS + "/" + segundo), "{\"nombre\": \"Cronista oficial\"}"))
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(deA.hacerConCsrf(json(put(PERSONALIZADOS + "/orden"),
                "{\"ids\": [\"" + segundo + "\", \"" + primero + "\"]}")).getResponse().getStatus()).isEqualTo(200);
        assertThat(nombres(deA, PERSONALIZADOS)).containsExactly("Cronista oficial", "Archivero");
        // No se mezclan con los cargos.
        assertThat(nombres(deA, CARGOS)).doesNotContain("Archivero");

        assertThat(deA.hacerConCsrf(delete(PERSONALIZADOS + "/" + primero)).getResponse().getStatus()).isEqualTo(204);
        assertThat(nombres(deA, PERSONALIZADOS)).containsExactly("Cronista oficial");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM permiso_perfil WHERE perfil_id = ?", Long.class,
                UUID.fromString(primero))).isZero();
    }

    @Test
    void unPerfilPersonalizadoQueAlguienTieneNoSeBorraYNoChocaConUnCargo() throws Exception {
        String perfil = id(deA.hacerConCsrf(json(post(PERSONALIZADOS), "{\"nombre\": \"Lector\"}")));
        datos.perfil(usuarioDe(deA), entidadA, codigoDe(perfil));

        MvcResult borrado = deA.hacerConCsrf(delete(PERSONALIZADOS + "/" + perfil));
        assertThat(borrado.getResponse().getStatus()).isEqualTo(409);
        assertThat(error(borrado)).isEqualTo("en_uso");
        assertThat(error(deA.hacerConCsrf(json(post(CARGOS), "{\"nombre\": \"lector\"}")))).isEqualTo("nombre_repetido");
        // Un cargo no se edita como personalizado, ni al revés.
        String cargo = id(deA.hacerConCsrf(json(post(CARGOS), "{\"nombre\": \"Prioste segundo\"}")));
        assertThat(deA.hacerConCsrf(delete(PERSONALIZADOS + "/" + cargo)).getResponse().getStatus()).isEqualTo(404);
        assertThat(deA.hacerConCsrf(delete(CARGOS + "/" + perfil)).getResponse().getStatus()).isEqualTo(404);
    }

    // --- Autorización y acceso cruzado ------------------------------------------------------------

    @Test
    void sinAccesosNoSeVeNiSeCambiaLaMatriz() throws Exception {
        String cargo = id(deA.hacerConCsrf(json(post(CARGOS), "{\"nombre\": \"Objetivo\"}")));
        Navegador tesoreria = personaDeA("TESORERIA");

        assertThat(tesoreria.hacer(get(PERMISOS)).getResponse().getStatus()).isEqualTo(403);
        assertThat(guardarFila(tesoreria, cargo, "{\"TESORERIA\": \"EDITAR\"}").getResponse().getStatus())
                .isEqualTo(403);
        assertThat(tesoreria.hacer(get(PERSONALIZADOS)).getResponse().getStatus()).isEqualTo(403);
        assertThat(tesoreria.hacerConCsrf(json(post(PERSONALIZADOS), "{\"nombre\": \"Intruso\"}"))
                .getResponse().getStatus()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM permiso_perfil WHERE perfil_id = ?", Long.class,
                UUID.fromString(cargo))).isZero();
    }

    @Test
    void conAccesosVerSeConsultaPeroNoSeCambia() throws Exception {
        String cargo = id(deA.hacerConCsrf(json(post(CARGOS), "{\"nombre\": \"Consultor\"}")));
        guardarFila(deA, cargo, "{\"ACCESOS\": \"VER\"}");
        Navegador consultor = personaDeA(codigoDe(cargo));

        assertThat(consultor.hacer(get(PERMISOS)).getResponse().getStatus()).isEqualTo(200);
        assertThat(guardarFila(consultor, cargo, "{\"ACCESOS\": \"EDITAR\"}").getResponse().getStatus())
                .isEqualTo(403);
    }

    @Test
    void elAdministradorDeBNoVeNiCambiaLaFilaDeUnPerfilDeA() throws Exception {
        String cargoDeA = id(deA.hacerConCsrf(json(post(CARGOS), "{\"nombre\": \"Solo de A\"}")));
        String personalizadoDeA = id(deA.hacerConCsrf(json(post(PERSONALIZADOS), "{\"nombre\": \"Propio de A\"}")));
        String administradorDeA = idPerfil(entidadA, "ADMINISTRADOR");

        for (String perfil : List.of(cargoDeA, personalizadoDeA, administradorDeA)) {
            MvcResult cambio = guardarFila(deB, perfil, "{\"TESORERIA\": \"EDITAR\"}");
            assertThat(cambio.getResponse().getStatus()).isEqualTo(404);
            assertThat(error(cambio)).isEqualTo("no_encontrado");
        }
        assertThat(deB.hacerConCsrf(json(put(PERSONALIZADOS + "/" + personalizadoDeA), "{\"nombre\": \"Robado\"}"))
                .getResponse().getStatus()).isEqualTo(404);
        assertThat(deB.hacerConCsrf(delete(PERSONALIZADOS + "/" + personalizadoDeA)).getResponse().getStatus())
                .isEqualTo(404);
        String matrizDeB = deB.hacer(get(PERMISOS)).getResponse().getContentAsString();
        assertThat(matrizDeB).doesNotContain(cargoDeA, personalizadoDeA, administradorDeA, "Propio de A");
        comprobarListadoDeBSinIds(PERSONALIZADOS, personalizadoDeA);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM permiso_perfil WHERE perfil_id IN (?, ?)", Long.class,
                UUID.fromString(cargoDeA), UUID.fromString(personalizadoDeA))).isZero();
    }

    @Test
    void losPermisosDeUnPerfilDeANoSeAplicanEnB() throws Exception {
        String cargo = id(deA.hacerConCsrf(json(post(CARGOS), "{\"nombre\": \"Compartido\"}")));
        guardarFila(deA, cargo, "{\"TESORERIA\": \"EDITAR\"}");
        Persona persona = Persona.nueva("Persona de A y de B", "hermano");
        UUID usuario = datos.usuarioEn(persona, entidadA, entidadB);
        datos.perfil(usuario, entidadA, codigoDe(cargo));
        // En B tiene un perfil con el mismo código, sin permisos.
        datos.perfil(usuario, entidadB, codigoDe(cargo));
        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(persona);

        cambiarEntidad(navegador, entidadB);
        assertThat(navegador.hacer(get(TESORERIA)).getResponse().getStatus()).isEqualTo(403);
        cambiarEntidad(navegador, entidadA);
        assertThat(navegador.hacer(get(TESORERIA)).getResponse().getStatus()).isEqualTo(200);
    }

    // --- Utilidades -------------------------------------------------------------------------------

    private static MvcResult guardarFila(Navegador navegador, String perfil, String permisos) throws Exception {
        return navegador.hacerConCsrf(json(put(PERMISOS + "/" + perfil), "{\"permisos\": " + permisos + "}"));
    }

    private Navegador personaDeA(String codigoPerfil) throws Exception {
        Persona persona = Persona.nueva("Persona de A con " + codigoPerfil, "hermano");
        datos.perfil(datos.usuarioEn(persona, entidadA), entidadA, codigoPerfil);
        return entrar(persona, entidadA);
    }

    private static void cambiarEntidad(Navegador navegador, UUID entidad) throws Exception {
        MvcResult cambio = navegador.hacerConCsrf(json(put("/api/yo/entidad-activa"),
                "{\"entidadId\": \"" + entidad + "\"}"));
        assertThat(cambio.getResponse().getStatus()).isEqualTo(200);
    }

    private String codigoDe(String perfil) {
        return jdbc.queryForObject("SELECT codigo FROM perfil WHERE id = ?", String.class, UUID.fromString(perfil));
    }

    private String idPerfil(UUID entidad, String codigo) {
        return jdbc.queryForObject("SELECT id FROM perfil WHERE entidad_id = ? AND codigo = ?", UUID.class, entidad,
                codigo).toString();
    }

    private static String id(MvcResult creado) throws Exception {
        assertThat(creado.getResponse().getStatus()).as("alta").isEqualTo(201);
        return JsonPath.read(creado.getResponse().getContentAsString(), "$.id");
    }

    private static List<String> nombres(Navegador navegador, String api) throws Exception {
        MvcResult listado = navegador.hacer(get(api));
        assertThat(listado.getResponse().getStatus()).isEqualTo(200);
        return JsonPath.read(listado.getResponse().getContentAsString(), "$[*].nombre");
    }

    private static String yo(Navegador navegador) throws Exception {
        return navegador.hacer(get("/api/yo")).getResponse().getContentAsString();
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder peticion, String cuerpo) {
        return peticion.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }

    private static String error(MvcResult resultado) throws Exception {
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.error");
    }

    private UUID usuarioDe(Navegador navegador) {
        try {
            return UUID.fromString(JsonPath.read(yo(navegador), "$.usuario.id"));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
