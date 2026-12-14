package es.mananta.entidad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Cargos y actos propios que edita el Administrador, y nombre propio de la sede (S11). */
class CargosYActosIT extends PruebaAccesoCruzado {

    private static final String CARGOS = "/api/entidad/cargos";
    private static final String ACTOS = "/api/entidad/actos";

    @BeforeEach
    void administradores() {
        datos.perfil(usuarioDe(deA), entidadA, "ADMINISTRADOR");
        datos.perfil(usuarioDe(deB), entidadB, "ADMINISTRADOR");
    }

    // --- Edición ---------------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {CARGOS, ACTOS})
    void elAdministradorCreaRenombraOrdenaYBorra(String api) throws Exception {
        String primero = id(crear(deA, api, "  Responsable   de  luces "));
        String segundo = id(crear(deA, api, "Archivero"));
        assertThat(nombres(deA, api)).containsExactly("Responsable de luces", "Archivero");

        MvcResult renombrado = deA.hacerConCsrf(json(put(api + "/" + segundo), "{\"nombre\": \"Archivo\"}"));
        assertThat(renombrado.getResponse().getStatus()).isEqualTo(200);

        MvcResult ordenado = deA.hacerConCsrf(json(put(api + "/orden"),
                "{\"ids\": [\"" + segundo + "\", \"" + primero + "\"]}"));
        assertThat(ordenado.getResponse().getStatus()).isEqualTo(200);
        assertThat(nombres(deA, api)).containsExactly("Archivo", "Responsable de luces");

        assertThat(deA.hacerConCsrf(delete(api + "/" + primero)).getResponse().getStatus()).isEqualTo(204);
        assertThat(nombres(deA, api)).containsExactly("Archivo");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE entidad_id = ? AND accion LIKE ?",
                Long.class, entidadA, (api.equals(CARGOS) ? "cargo" : "tipo_acto") + ".%")).isEqualTo(5);
    }

    @ParameterizedTest
    @ValueSource(strings = {CARGOS, ACTOS})
    void dosConElMismoNombreNoPueden(String api) throws Exception {
        crear(deA, api, "Prioste");
        String otro = id(crear(deA, api, "Fiscal"));

        MvcResult repetido = deA.hacerConCsrf(json(post(api), "{\"nombre\": \"PRIOSTE\"}"));
        assertThat(repetido.getResponse().getStatus()).isEqualTo(409);
        assertThat(error(repetido)).isEqualTo("nombre_repetido");
        MvcResult renombrado = deA.hacerConCsrf(json(put(api + "/" + otro), "{\"nombre\": \"prioste\"}"));
        assertThat(error(renombrado)).isEqualTo("nombre_repetido");

        // Cada entidad tiene su propia lista: B puede usar el mismo nombre.
        assertThat(crear(deB, api, "Prioste").getResponse().getStatus()).isEqualTo(201);
    }

    @ParameterizedTest
    @ValueSource(strings = {CARGOS, ACTOS})
    void nombresVaciosLargosYOrdenesIncompletosSeRechazan(String api) throws Exception {
        String uno = id(crear(deA, api, "Uno"));
        crear(deA, api, "Dos");

        assertThat(error(deA.hacerConCsrf(json(post(api), "{\"nombre\": \"   \"}")))).isEqualTo("validacion");
        assertThat(error(deA.hacerConCsrf(json(post(api), "{\"nombre\": \"" + "x".repeat(101) + "\"}"))))
                .isEqualTo("validacion");
        MvcResult incompleto = deA.hacerConCsrf(json(put(api + "/orden"), "{\"ids\": [\"" + uno + "\"]}"));
        assertThat(incompleto.getResponse().getStatus()).isEqualTo(422);
        assertThat(nombres(deA, api)).containsExactly("Uno", "Dos");
    }

    @Test
    void unCargoQueAlguienTieneNoSePuedeBorrar() throws Exception {
        String cargo = id(crear(deA, CARGOS, "Costalero mayor"));
        String codigo = jdbc.queryForObject("SELECT codigo FROM perfil WHERE id = ?", String.class,
                UUID.fromString(cargo));
        assertThat(codigo).isEqualTo("COSTALERO_MAYOR");
        datos.perfil(usuarioDe(deA), entidadA, codigo);

        MvcResult borrado = deA.hacerConCsrf(delete(CARGOS + "/" + cargo));

        assertThat(borrado.getResponse().getStatus()).isEqualTo(409);
        assertThat(error(borrado)).isEqualTo("en_uso");
    }

    @Test
    void losPerfilesBaseNoSonCargosNiSeTocanDesdeAqui() throws Exception {
        UUID administrador = jdbc.queryForObject(
                "SELECT id FROM perfil WHERE entidad_id = ? AND codigo = 'ADMINISTRADOR'", UUID.class, entidadA);

        assertThat(deA.hacerConCsrf(json(put(CARGOS + "/" + administrador), "{\"nombre\": \"Jefe\"}"))
                .getResponse().getStatus()).isEqualTo(404);
        assertThat(deA.hacerConCsrf(delete(CARGOS + "/" + administrador)).getResponse().getStatus()).isEqualTo(404);
        assertThat(deA.hacer(get(CARGOS)).getResponse().getContentAsString()).doesNotContain("ADMINISTRADOR");
    }

    // --- Autorización y acceso cruzado ------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {CARGOS, ACTOS})
    void sinConfiguracionNoSeVenNiSeEditan(String api) throws Exception {
        String propio = id(crear(deA, api, "Del Administrador"));
        Persona persona = Persona.nueva("Tesorería de A", "hermano");
        datos.perfil(datos.usuarioEn(persona, entidadA), entidadA, "TESORERIA");
        Navegador tesoreria = entrar(persona, entidadA);

        assertThat(tesoreria.hacer(get(api)).getResponse().getStatus()).isEqualTo(403);
        assertThat(tesoreria.hacerConCsrf(json(post(api), "{\"nombre\": \"Intruso\"}")).getResponse().getStatus())
                .isEqualTo(403);
        assertThat(tesoreria.hacerConCsrf(delete(api + "/" + propio)).getResponse().getStatus()).isEqualTo(403);
        assertThat(nombres(deA, api)).containsExactly("Del Administrador");
    }

    @ParameterizedTest
    @ValueSource(strings = {CARGOS, ACTOS})
    void editarEnANoAfectaABNiBAdivinandoIds(String api) throws Exception {
        String deEntidadA = id(crear(deA, api, "Solo de A"));
        String deEntidadB = id(crear(deB, api, "Solo de B"));

        MvcResult renombrado = deB.hacerConCsrf(json(put(api + "/" + deEntidadA), "{\"nombre\": \"Robado\"}"));
        assertThat(renombrado.getResponse().getStatus()).isEqualTo(404);
        assertThat(error(renombrado)).isEqualTo("no_encontrado");
        assertThat(deB.hacerConCsrf(delete(api + "/" + deEntidadA)).getResponse().getStatus()).isEqualTo(404);
        MvcResult orden = deB.hacerConCsrf(json(put(api + "/orden"), "{\"ids\": [\"" + deEntidadA + "\"]}"));
        assertThat(orden.getResponse().getStatus()).isEqualTo(422);
        comprobarListadoDeBSinIds(api, deEntidadA);

        // Renombrar en A deja intacto lo de B.
        deA.hacerConCsrf(json(put(api + "/" + deEntidadA), "{\"nombre\": \"Solo de B\"}"));
        assertThat(nombres(deA, api)).containsExactly("Solo de B");
        assertThat(nombres(deB, api)).containsExactly("Solo de B");
        assertThat(deB.hacer(get(api)).getResponse().getContentAsString()).contains(deEntidadB)
                .doesNotContain(deEntidadA);
    }

    // --- Nombre de la sede ------------------------------------------------------------------------

    @Test
    void elNombrePropioDeLaSedeLlegaAApiYoSoloEnSuEntidad() throws Exception {
        assertThat(yo(deA)).doesNotContain("nombreSede");

        MvcResult guardado = deA.hacerConCsrf(json(put("/api/entidad/configuracion"),
                "{\"nombreSede\": \"  Cuartel   de la Calle Aguilar \"}"));

        assertThat(guardado.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(guardado.getResponse().getContentAsString(), "$.nombreSede"))
                .isEqualTo("Cuartel de la Calle Aguilar");
        assertThat((String) JsonPath.read(yo(deA), "$.entidadActiva.nombreSede"))
                .isEqualTo("Cuartel de la Calle Aguilar");
        assertThat((String) JsonPath.read(yo(deA), "$.entidadActiva.tipo")).isEqualTo("CORPORACION");
        assertThat(yo(deB)).doesNotContain("Calle Aguilar");
        assertThat((String) JsonPath.read(yo(deB), "$.entidadActiva.tipo")).isEqualTo("COFRADIA");

        // Vacío vuelve al nombre del tipo.
        deA.hacerConCsrf(json(put("/api/entidad/configuracion"), "{\"nombreSede\": \"\"}"));
        assertThat(yo(deA)).doesNotContain("nombreSede");
    }

    // --- Utilidades -------------------------------------------------------------------------------

    private static MvcResult crear(Navegador navegador, String api, String nombre) throws Exception {
        return navegador.hacerConCsrf(json(post(api), "{\"nombre\": \"" + nombre + "\"}"));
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

    private static MockHttpServletRequestBuilder json(
            MockHttpServletRequestBuilder peticion, String cuerpo) {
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
