package es.mananta.censo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Ficha de hermano (S15): alta, edición, búsqueda, cifrado, unicidad, permisos y acceso vinculado. */
class HermanosIT extends PruebaAccesoCruzado {

    private static final String HERMANOS = "/api/censo/hermanos";
    private static final String DNI = "12345678Z";
    private static final String NIE = "X1234567L";
    private static final String IBAN = "ES9121000418450200051332";
    private static final String OTRO_IBAN = "ES7620770024003102575766";

    /** Gestor del censo y de los accesos en A y en B. */
    private Navegador gestorA;
    private Navegador gestorB;

    @BeforeEach
    void gestores() throws Exception {
        AUTH.olvidarFallos();
        for (UUID entidad : List.of(entidadA, entidadB)) {
            jdbc.update("""
                    INSERT INTO perfil (id, entidad_id, codigo, nombre, tipo, editable)
                    VALUES (?, ?, 'HERMANO', 'Hermano', 'BASE', false) ON CONFLICT (entidad_id, codigo) DO NOTHING""",
                    UUID.randomUUID(), entidad);
        }
        gestorA = personaCon(entidadA, "CENSO:EDITAR", "ACCESOS:EDITAR");
        gestorB = personaCon(entidadB, "CENSO:EDITAR", "ACCESOS:EDITAR");
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void dniIbanTelefonoYDireccionNoSeLeenEnClaroEnLaBase() throws Exception {
        MvcResult alta = crear(gestorA, """
                {"nombre": "Ana", "apellido1": "Pérez", "dni": "12345678-z", "iban": "ES91 2100 0418 4502 0005 1332",
                 "telefono": "600 111 222", "direccion": "Calle Aguilar 3", "codigoPostal": "14500"}""");

        assertThat(alta.getResponse().getStatus()).isEqualTo(201);
        String cuerpo = alta.getResponse().getContentAsString();
        assertThat((String) JsonPath.read(cuerpo, "$.dni")).isEqualTo(DNI);
        assertThat((String) JsonPath.read(cuerpo, "$.finalIban")).isEqualTo("1332");
        assertThat(cuerpo).as("la API nunca devuelve el IBAN entero").doesNotContain(IBAN);
        Map<String, Object> fila = jdbc.queryForMap(
                "SELECT dni, dni_huella, iban, telefono, direccion, codigo_postal FROM hermano WHERE id = ?",
                UUID.fromString(JsonPath.read(cuerpo, "$.id")));
        assertThat(fila.get("dni").toString()).startsWith("v").doesNotContain("12345678");
        assertThat(fila.get("iban").toString()).startsWith("v").doesNotContain("0418");
        assertThat(fila.get("telefono").toString()).startsWith("v").doesNotContain("600");
        assertThat(fila.get("direccion").toString()).startsWith("v").doesNotContain("Aguilar");
        assertThat(fila.get("codigo_postal").toString()).startsWith("v").doesNotContain("14500");
        assertThat(fila.get("dni_huella").toString()).hasSize(64).doesNotContain("12345678");
    }

    @Test
    void elNumeroDeHermanoEsUnicoEnLaEntidadPeroSePuedeRepetirEnOtra() throws Exception {
        assertThat(crear(gestorA, hermano("Uno", 7, null)).getResponse().getStatus()).isEqualTo(201);

        MvcResult repetido = crear(gestorA, hermano("Dos", 7, null));
        MvcResult enB = crear(gestorB, hermano("Tres", 7, null));

        assertThat(repetido.getResponse().getStatus()).isEqualTo(409);
        assertThat(error(repetido)).isEqualTo("numero_duplicado");
        assertThat(enB.getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void elDniEsUnicoEnLaEntidadPeroSePuedeRepetirEnOtra() throws Exception {
        assertThat(crear(gestorA, hermano("Uno", null, DNI)).getResponse().getStatus()).isEqualTo(201);

        MvcResult repetido = crear(gestorA, hermano("Dos", null, "12.345.678 z"));
        MvcResult enB = crear(gestorB, hermano("Tres", null, DNI));

        assertThat(repetido.getResponse().getStatus()).isEqualTo(409);
        assertThat(error(repetido)).isEqualTo("dni_duplicado");
        assertThat(enB.getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void sinNumeroSeAsignaElSiguienteLibre() throws Exception {
        crear(gestorA, hermano("Primero", 40, null));

        String siguiente = gestorA.hacer(get(HERMANOS + "/siguiente-numero")).getResponse().getContentAsString();
        MvcResult alta = crear(gestorA, hermano("Segundo", null, null));

        assertThat((Integer) JsonPath.read(siguiente, "$.numero")).isEqualTo(41);
        assertThat((Integer) JsonPath.read(alta.getResponse().getContentAsString(), "$.numero")).isEqualTo(41);
        assertThat((String) JsonPath.read(alta.getResponse().getContentAsString(), "$.estado")).isEqualTo("ACTIVO");
        assertThat((String) JsonPath.read(alta.getResponse().getContentAsString(), "$.fechaAlta")).isNotBlank();
    }

    // --- Validaciones ----------------------------------------------------------------------------

    @Test
    void validaLaLetraDelDniElIbanYLosObligatorios() throws Exception {
        assertThat(campoConError(crear(gestorA, hermano("Letra mal", null, "12345678A")))).isEqualTo("dni");
        assertThat(campoConError(crear(gestorA, """
                {"nombre": "Iban", "apellido1": "Malo", "iban": "ES9121000418450200051333"}"""))).isEqualTo("iban");
        assertThat(campoConError(crear(gestorA, """
                {"nombre": "Sin apellido", "apellido1": " "}"""))).isEqualTo("apellido1");
        assertThat(campoConError(crear(gestorA, """
                {"nombre": "Futuro", "apellido1": "X", "fechaNacimiento": "2999-01-01"}"""))).isEqualTo("fechaNacimiento");
        assertThat(campoConError(crear(gestorA, """
                {"nombre": "Antes", "apellido1": "X", "fechaNacimiento": "2000-01-01", "fechaAlta": "1999-01-01"}""")))
                .isEqualTo("fechaAlta");
        // NIE e IBAN extranjero válidos.
        assertThat(crear(gestorA, """
                {"nombre": "Nie", "apellido1": "Bueno", "dni": "x1234567l", "iban": "DE89370400440532013000"}""")
                .getResponse().getStatus()).isEqualTo(201);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM hermano WHERE entidad_id = ?", Long.class, entidadA))
                .isEqualTo(1);
    }

    // --- Búsqueda y edición ----------------------------------------------------------------------

    @Test
    void buscaPorNombreSinTildesPorNumeroYPorDni() throws Exception {
        crear(gestorA, """
                {"numero": 12, "nombre": "José María", "apellido1": "Núñez", "apellido2": "Ruiz", "dni": "%s"}"""
                .formatted(DNI));
        crear(gestorA, """
                {"numero": 30, "nombre": "Lucía", "apellido1": "García", "dni": "%s"}""".formatted(NIE));

        assertThat(nombres(buscar(gestorA, "nunez"))).containsExactly("José María");
        assertThat(nombres(buscar(gestorA, "LUCIA garcia"))).containsExactly("Lucía");
        assertThat(nombres(buscar(gestorA, "30"))).containsExactly("Lucía");
        assertThat(nombres(buscar(gestorA, "12345678-Z"))).containsExactly("José María");
        assertThat(nombres(buscar(gestorA, "50%"))).isEmpty();
        assertThat(nombres(buscar(gestorA, ""))).containsExactly("José María", "Lucía");
    }

    @Test
    void editarConservaElIbanSiNoSeEnviaYAuditaSoloLosNombresDeLosCampos() throws Exception {
        String id = id(crear(gestorA, """
                {"nombre": "Ana", "apellido1": "Pérez", "iban": "%s", "telefono": "600111222"}""".formatted(IBAN)));

        MvcResult sinIban = cambiar(gestorA, id, """
                {"nombre": "Ana", "apellido1": "Pérez", "telefono": "699999999"}""");
        MvcResult otroIban = cambiar(gestorA, id, """
                {"nombre": "Ana", "apellido1": "Pérez", "telefono": "699999999", "iban": "%s"}""".formatted(OTRO_IBAN));
        MvcResult quitado = cambiar(gestorA, id, """
                {"nombre": "Ana", "apellido1": "Pérez", "telefono": "699999999", "quitarIban": true}""");

        assertThat((String) JsonPath.read(sinIban.getResponse().getContentAsString(), "$.finalIban")).isEqualTo("1332");
        assertThat((String) JsonPath.read(sinIban.getResponse().getContentAsString(), "$.telefono")).isEqualTo("699999999");
        assertThat((String) JsonPath.read(otroIban.getResponse().getContentAsString(), "$.finalIban")).isEqualTo("5766");
        assertThat((Object) JsonPath.read(quitado.getResponse().getContentAsString(), "$.finalIban")).isNull();
        List<String> detalles = jdbc.queryForList(
                "SELECT detalle::text FROM auditoria WHERE accion = 'hermano.editar' AND recurso_id = ? ORDER BY instante",
                String.class, id);
        assertThat(detalles).hasSize(3);
        assertThat(detalles.getFirst()).contains("telefono").doesNotContain("699999999").doesNotContain("600111222");
        assertThat(String.join(" ", detalles)).doesNotContain("1332").doesNotContain("5766");
    }

    @Test
    void cadaConsultaDeUnaFichaQuedaEnLaAuditoria() throws Exception {
        String id = id(crear(gestorA, hermano("Consultado", null, null)));

        gestorA.hacer(get(HERMANOS + "/" + id));
        gestorA.hacer(get(HERMANOS + "/" + id));

        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM auditoria WHERE accion = 'hermano.consultar' AND recurso_id = ? AND entidad_id = ?",
                Long.class, id, entidadA)).isEqualTo(2);
    }

    // --- Autorización ----------------------------------------------------------------------------

    @Test
    void conCensoVerSeConsultaPeroNoSeCambiaYSinCensoNadaDeNada() throws Exception {
        String id = id(crear(gestorA, hermano("Visible", null, null)));
        Navegador consultor = personaCon(entidadA, "CENSO:VER");
        Navegador sinCenso = personaCon(entidadA, "TESORERIA:EDITAR");

        assertThat(consultor.hacer(get(HERMANOS)).getResponse().getStatus()).isEqualTo(200);
        assertThat(consultor.hacer(get(HERMANOS + "/" + id)).getResponse().getStatus()).isEqualTo(200);
        assertThat(crear(consultor, hermano("Colado", null, null)).getResponse().getStatus()).isEqualTo(403);
        assertThat(cambiar(consultor, id, hermano("Cambiado", null, null)).getResponse().getStatus()).isEqualTo(403);
        assertThat(sinCenso.hacer(get(HERMANOS)).getResponse().getStatus()).isEqualTo(403);
        assertThat(sinCenso.hacer(get(HERMANOS + "/" + id)).getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void darOVincularAccesoExigeTambienEditarAccesos() throws Exception {
        String id = id(crear(gestorA, hermano("Con correo", null, null, "con-correo@ejemplo.test")));
        Navegador soloCenso = personaCon(entidadA, "CENSO:EDITAR", "ACCESOS:VER");
        UUID membresia = membresiaDe(soloCenso, entidadA);

        MvcResult invitar = soloCenso.hacerConCsrf(post(HERMANOS + "/" + id + "/acceso"));
        MvcResult vincular = vincular(soloCenso, id, membresia);
        MvcResult desvincular = soloCenso.hacerConCsrf(delete(HERMANOS + "/" + id + "/acceso"));

        assertThat(invitar.getResponse().getStatus()).isEqualTo(403);
        assertThat(error(invitar)).isEqualTo("sin_permiso");
        assertThat(vincular.getResponse().getStatus()).isEqualTo(403);
        assertThat(desvincular.getResponse().getStatus()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM acceso_pendiente WHERE hermano_id = ?", Long.class,
                UUID.fromString(id))).isZero();
    }

    // --- Acceso cruzado --------------------------------------------------------------------------

    @Test
    void desdeBNoSeVeNiSeTocaUnaFichaDeA() throws Exception {
        String id = id(crear(gestorA, """
                {"nombre": "Solo", "apellido1": "De A", "dni": "%s", "email": "solo-de-a@ejemplo.test"}"""
                .formatted(DNI)));
        String ruta = HERMANOS + "/" + id;
        String antes = jdbc.queryForObject("SELECT nombre || actualizado FROM hermano WHERE id = ?", String.class,
                UUID.fromString(id));

        assertThat(gestorB.hacer(get(ruta)).getResponse().getStatus()).isEqualTo(404);
        assertThat(error(gestorB.hacer(get(ruta)))).isEqualTo("no_encontrado");
        assertThat(cambiar(gestorB, id, hermano("Cambiado desde B", null, null)).getResponse().getStatus())
                .isEqualTo(404);
        assertThat(gestorB.hacerConCsrf(post(ruta + "/acceso")).getResponse().getStatus()).isEqualTo(404);
        assertThat(vincular(gestorB, id, membresiaDe(gestorB, entidadB)).getResponse().getStatus()).isEqualTo(404);
        assertThat(gestorB.hacerConCsrf(delete(ruta + "/acceso")).getResponse().getStatus()).isEqualTo(404);
        assertThat(buscar(gestorB, "")).doesNotContain(id);
        assertThat(buscar(gestorB, DNI)).doesNotContain(id);
        assertThat(buscar(gestorB, "solo")).doesNotContain(id);
        assertThat(jdbc.queryForObject("SELECT nombre || actualizado FROM hermano WHERE id = ?", String.class,
                UUID.fromString(id))).isEqualTo(antes);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM acceso_pendiente WHERE hermano_id = ?", Long.class,
                UUID.fromString(id))).isZero();
    }

    @Test
    void desdeANoSeVinculaUnaFichaConUnaPersonaDeB() throws Exception {
        String id = id(crear(gestorA, hermano("Ficha de A", null, null)));

        MvcResult resultado = vincular(gestorA, id, membresiaDe(gestorB, entidadB));

        assertThat(resultado.getResponse().getStatus()).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM membresia WHERE hermano_id = ?", Long.class,
                UUID.fromString(id))).isZero();
    }

    @Test
    void laBaseImpideVincularUnaMembresiaConUnaFichaDeOtraEntidad() throws Exception {
        String deB = id(crear(gestorB, hermano("Ficha de B", null, null)));

        assertThatThrownBy(() -> jdbc.update("UPDATE membresia SET hermano_id = ? WHERE id = ?",
                UUID.fromString(deB), membresiaDe(gestorA, entidadA)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // --- Acceso a la aplicación ------------------------------------------------------------------

    @Test
    void alAceptarLaInvitacionDeLaFichaLaMembresiaQuedaVinculada() throws Exception {
        Persona lucia = Persona.nueva("Lucía Hermana", "hermano");
        String id = id(crear(gestorA, hermano("Lucía", null, null, lucia.email())));

        MvcResult invitacion = gestorA.hacerConCsrf(post(HERMANOS + "/" + id + "/acceso"));
        assertThat(invitacion.getResponse().getStatus()).isEqualTo(201);
        assertThat((List<String>) JsonPath.read(invitacion.getResponse().getContentAsString(), "$.perfiles"))
                .containsExactly("HERMANO");
        assertThat(estadoAcceso(id)).isEqualTo("INVITACION_PENDIENTE");
        assertThat(error(gestorA.hacerConCsrf(post(HERMANOS + "/" + id + "/acceso")))).isEqualTo("invitacion_duplicada");

        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(lucia);

        assertThat(jdbc.queryForObject("""
                SELECT m.hermano_id FROM membresia m JOIN usuario u ON u.id = m.usuario_id
                 WHERE u.sub = ? AND m.entidad_id = ?""", UUID.class, lucia.sub(), entidadA))
                .isEqualTo(UUID.fromString(id));
        assertThat(estadoAcceso(id)).isEqualTo("CON_ACCESO");
        String listado = gestorA.hacer(get(HERMANOS)).getResponse().getContentAsString();
        assertThat((List<String>) JsonPath.read(listado, "$.elementos[?(@.id == '" + id + "')].acceso"))
                .containsExactly("CON_ACCESO");
        MvcResult otraVez = gestorA.hacerConCsrf(post(HERMANOS + "/" + id + "/acceso"));
        assertThat(error(otraVez)).isEqualTo("ficha_ya_vinculada");
    }

    @Test
    void sinCorreoNoSePuedeDarAcceso() throws Exception {
        String id = id(crear(gestorA, hermano("Sin correo", null, null)));

        MvcResult resultado = gestorA.hacerConCsrf(post(HERMANOS + "/" + id + "/acceso"));

        assertThat(resultado.getResponse().getStatus()).isEqualTo(422);
        assertThat(campoConError(resultado)).isEqualTo("email");
    }

    @Test
    void seVinculaAQuienYaTieneAccesoUnaSolaVezYSeDesvincula() throws Exception {
        Persona persona = Persona.nueva("Ya entraba", "hermano");
        UUID usuario = datos.usuarioEn(persona, entidadA);
        datos.perfil(usuario, entidadA, "HERMANO");
        UUID membresia = jdbc.queryForObject("SELECT id FROM membresia WHERE usuario_id = ? AND entidad_id = ?",
                UUID.class, usuario, entidadA);
        String ficha = id(crear(gestorA, hermano("Primera", null, null)));
        String otra = id(crear(gestorA, hermano("Segunda", null, null)));

        MvcResult vinculada = vincular(gestorA, ficha, membresia);
        MvcResult otraFicha = vincular(gestorA, otra, membresia);
        MvcResult otraPersona = vincular(gestorA, ficha, membresiaDe(gestorA, entidadA));

        assertThat(vinculada.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(vinculada.getResponse().getContentAsString(), "$.estado"))
                .isEqualTo("CON_ACCESO");
        assertThat(error(otraFicha)).isEqualTo("ficha_ya_vinculada");
        assertThat(error(otraPersona)).isEqualTo("ficha_ya_vinculada");
        String sinFicha = gestorA.hacer(get("/api/entidad/usuarios?sinFicha=true")).getResponse().getContentAsString();
        assertThat(sinFicha).doesNotContain(membresia.toString());

        MvcResult desvinculada = gestorA.hacerConCsrf(delete(HERMANOS + "/" + ficha + "/acceso"));

        assertThat(desvinculada.getResponse().getStatus()).isEqualTo(204);
        assertThat(estadoAcceso(ficha)).isEqualTo("SIN_ACCESO");
        assertThat(jdbc.queryForObject("SELECT estado FROM membresia WHERE id = ?", String.class, membresia))
                .as("la persona conserva su acceso").isEqualTo("ACTIVA");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM auditoria WHERE accion IN ('hermano.vincular', 'hermano.desvincular') AND recurso_id = ?",
                Long.class, membresia.toString())).isEqualTo(2);
    }

    // --- Utilidades ------------------------------------------------------------------------------

    private Navegador personaCon(UUID entidad, String... permisos) throws Exception {
        String codigo = "P_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID perfil = UUID.randomUUID();
        jdbc.update("INSERT INTO perfil (id, entidad_id, codigo, nombre, tipo, editable) VALUES (?, ?, ?, ?, 'PERSONALIZADO', true)",
                perfil, entidad, codigo, codigo);
        for (String permiso : permisos) {
            String[] partes = permiso.split(":");
            jdbc.update("INSERT INTO permiso_perfil (id, entidad_id, perfil_id, modulo, nivel) VALUES (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), entidad, perfil, partes[0], partes[1]);
        }
        Persona persona = Persona.nueva("Persona con " + String.join(",", permisos), "hermano");
        UUID usuario = datos.usuarioEn(persona, entidad);
        datos.perfil(usuario, entidad, codigo);
        return entrar(persona, entidad);
    }

    private MvcResult crear(Navegador navegador, String json) throws Exception {
        return navegador.hacerConCsrf(post(HERMANOS).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private MvcResult cambiar(Navegador navegador, String id, String json) throws Exception {
        return navegador.hacerConCsrf(put(HERMANOS + "/" + id).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private MvcResult vincular(Navegador navegador, String id, UUID membresia) throws Exception {
        return navegador.hacerConCsrf(put(HERMANOS + "/" + id + "/acceso").contentType(MediaType.APPLICATION_JSON)
                .content("{\"membresiaId\": \"" + membresia + "\"}"));
    }

    private String buscar(Navegador navegador, String texto) throws Exception {
        MvcResult resultado = navegador.hacer(get(HERMANOS).param("buscar", texto));
        assertThat(resultado.getResponse().getStatus()).isEqualTo(200);
        return resultado.getResponse().getContentAsString();
    }

    private String estadoAcceso(String id) throws Exception {
        return JsonPath.read(gestorA.hacer(get(HERMANOS + "/" + id)).getResponse().getContentAsString(), "$.acceso.estado");
    }

    private static List<String> nombres(String listado) {
        return JsonPath.read(listado, "$.elementos[*].nombre");
    }

    private static String hermano(String nombre, Integer numero, String dni) {
        return hermano(nombre, numero, dni, null);
    }

    private static String hermano(String nombre, Integer numero, String dni, String email) {
        return """
                {"nombre": "%s", "apellido1": "Prueba", "numero": %s, "dni": %s, "email": %s}"""
                .formatted(nombre, numero, dni == null ? "null" : "\"" + dni + "\"",
                        email == null ? "null" : "\"" + email + "\"");
    }

    private static String id(MvcResult resultado) throws Exception {
        assertThat(resultado.getResponse().getStatus()).as(resultado.getResponse().getContentAsString()).isEqualTo(201);
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.id");
    }

    private static String error(MvcResult resultado) throws Exception {
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.error");
    }

    private static String campoConError(MvcResult resultado) throws Exception {
        assertThat(resultado.getResponse().getStatus()).as(resultado.getResponse().getContentAsString()).isEqualTo(422);
        List<String> campos = JsonPath.read(resultado.getResponse().getContentAsString(), "$.campos[*].campo");
        return campos.getFirst();
    }

    private UUID membresiaDe(Navegador navegador, UUID entidad) throws Exception {
        String yo = navegador.hacer(get("/api/yo")).getResponse().getContentAsString();
        UUID usuario = UUID.fromString(JsonPath.read(yo, "$.usuario.id"));
        return jdbc.queryForObject("SELECT id FROM membresia WHERE usuario_id = ? AND entidad_id = ? AND estado = 'ACTIVA'",
                UUID.class, usuario, entidad);
    }
}
