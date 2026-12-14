package es.mananta.acceso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import es.mananta.DatosPrueba;
import es.mananta.Navegador;
import es.mananta.PruebaIntegracion;
import es.mananta.ServidorOidcSimulado.InvitacionRecibida;
import es.mananta.ServidorOidcSimulado.Persona;

/**
 * Invitación del Administrador de una entidad por el SuperAdmin (S09): lo que se pide a auth-server, la
 * outbox con reintentos, reenviar, anular, autorización, acceso cruzado y límite de frecuencia.
 */
class InvitacionesIT extends PruebaIntegracion {

    private static final String API = "/api/plataforma/entidades";

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EnvioInvitaciones envio;

    DatosPrueba datos;
    Navegador superAdmin;
    Persona sofia;

    @BeforeEach
    void preparar() throws Exception {
        AUTH.olvidarFallos();
        datos = new DatosPrueba(jdbc);
        sofia = Persona.nueva("Sofía SuperAdmin", "superadmin");
        superAdmin = new Navegador(mvc, AUTH);
        superAdmin.entrar(sofia);
    }

    @AfterEach
    void limpiar() {
        AUTH.olvidarFallos();
    }

    // --- Lo que se pide a auth-server ------------------------------------------------------------------

    @Test
    void invitarPideRolHermanoConAllowExistingYNuncaUnRolDeAdministracion() throws Exception {
        String entidad = crearEntidad("Corporación de los Invitados");
        String email = correoNuevo();

        MvcResult respuesta = invitar(entidad, email.toUpperCase(), "Ana Administradora");

        assertThat(respuesta.getResponse().getStatus()).isEqualTo(201);
        String cuerpo = respuesta.getResponse().getContentAsString();
        assertThat((String) JsonPath.read(cuerpo, "$.email")).as("correo normalizado").isEqualTo(email);
        assertThat((String) JsonPath.read(cuerpo, "$.estado")).isEqualTo("PENDIENTE");
        assertThat((List<String>) JsonPath.read(cuerpo, "$.perfiles")).containsExactly("ADMINISTRADOR");
        assertThat((String) JsonPath.read(cuerpo, "$.envio")).as("se envía en el momento").isEqualTo("ENVIADA");

        List<InvitacionRecibida> recibidas = AUTH.invitacionesA(email);
        assertThat(recibidas).hasSize(1);
        Map<String, Object> enviado = recibidas.getFirst().cuerpo();
        assertThat(enviado).containsEntry("role", "hermano")
                .containsEntry("allowExisting", true)
                .containsEntry("displayName", "Ana Administradora")
                .containsEntry("email", email);
        assertThat(enviado.keySet()).containsExactlyInAnyOrder("email", "role", "allowExisting", "displayName");
        assertThat(jdbc.queryForObject("SELECT invitacion_id FROM acceso_pendiente WHERE id = ?", String.class,
                UUID.fromString(JsonPath.read(cuerpo, "$.id")))).isEqualTo(recibidas.getFirst().id());
    }

    @Test
    void laInvitacionSeListaEnSuEntidad() throws Exception {
        String entidad = crearEntidad("Cofradía del Listado");
        String email = correoNuevo();
        invitar(entidad, email, null);

        String lista = superAdmin.hacer(get(API + "/" + entidad + "/invitaciones")).getResponse().getContentAsString();

        assertThat((List<String>) JsonPath.read(lista, "$[*].email")).containsExactly(email);
        assertThat((List<String>) JsonPath.read(lista, "$[*].estado")).containsExactly("PENDIENTE");
    }

    /** Regresión (estabilización antes de S10): caduca a los 7 días, como el enlace de auth-server. */
    @Test
    void laInvitacionCaducaALosSieteDiasComoElEnlaceDeAuthServer() throws Exception {
        String entidad = crearEntidad("Cofradía de la Caducidad");
        String cuerpo = invitar(entidad, correoNuevo(), null).getResponse().getContentAsString();

        Instant creado = Instant.parse(JsonPath.read(cuerpo, "$.creado"));
        Instant caduca = Instant.parse(JsonPath.read(cuerpo, "$.caduca"));
        assertThat(java.time.Duration.between(creado, caduca))
                .isBetween(java.time.Duration.ofDays(7).minusMinutes(1), java.time.Duration.ofDays(7).plusMinutes(1));
    }

    @Test
    void unaSegundaInvitacionPendienteAlMismoCorreoDa409() throws Exception {
        String entidad = crearEntidad("Corporación Duplicada");
        String email = correoNuevo();
        invitar(entidad, email, null);

        MvcResult segunda = invitar(entidad, email.toUpperCase(), null);

        assertThat(segunda.getResponse().getStatus()).isEqualTo(409);
        assertThat(error(segunda)).isEqualTo("invitacion_duplicada");
        assertThat(AUTH.invitacionesA(email)).hasSize(1);
    }

    @Test
    void unCorreoNoValidoDa422() throws Exception {
        String entidad = crearEntidad("Corporación Validada");

        MvcResult respuesta = invitar(entidad, "no-es-un-correo", null);

        assertThat(respuesta.getResponse().getStatus()).isEqualTo(422);
        assertThat(error(respuesta)).isEqualTo("validacion");
    }

    // --- Reenviar y anular -----------------------------------------------------------------------------

    @Test
    void reenviarAnulaLaAnteriorEnAuthServerYEnviaOtra() throws Exception {
        String entidad = crearEntidad("Corporación del Reenvío");
        String email = correoNuevo();
        String primera = JsonPath.read(invitar(entidad, email, "Luis").getResponse().getContentAsString(), "$.id");
        String idAuthPrimera = AUTH.invitacionesA(email).getFirst().id();

        MvcResult reenvio = superAdmin.hacerConCsrf(post(API + "/" + entidad + "/invitaciones/" + primera + "/reenviar"));

        assertThat(reenvio.getResponse().getStatus()).isEqualTo(201);
        String nueva = JsonPath.read(reenvio.getResponse().getContentAsString(), "$.id");
        assertThat(nueva).isNotEqualTo(primera);
        assertThat(estado(primera)).isEqualTo("ANULADO");
        assertThat(estado(nueva)).isEqualTo("PENDIENTE");
        assertThat(AUTH.anuladas()).contains(idAuthPrimera);
        assertThat(AUTH.invitacionesA(email)).hasSize(2);
        assertThat(AUTH.invitacionesA(email).get(1).cuerpo()).containsEntry("role", "hermano");
    }

    @Test
    void anularLaQuitaDeAuthServerYNoSePuedeAnularDosVeces() throws Exception {
        String entidad = crearEntidad("Corporación Anulada");
        String email = correoNuevo();
        String id = JsonPath.read(invitar(entidad, email, null).getResponse().getContentAsString(), "$.id");

        MvcResult anulada = superAdmin.hacerConCsrf(delete(API + "/" + entidad + "/invitaciones/" + id));

        assertThat(anulada.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(anulada.getResponse().getContentAsString(), "$.estado")).isEqualTo("ANULADO");
        assertThat(AUTH.anuladas()).contains(AUTH.invitacionesA(email).getFirst().id());
        assertThat(jdbc.queryForObject("SELECT operacion FROM acceso_pendiente WHERE id = ?", String.class,
                UUID.fromString(id))).isNull();

        MvcResult otraVez = superAdmin.hacerConCsrf(delete(API + "/" + entidad + "/invitaciones/" + id));
        assertThat(otraVez.getResponse().getStatus()).isEqualTo(409);
    }

    // --- Outbox y reintentos ---------------------------------------------------------------------------

    @Test
    void unFallo502SeReintentaHastaQueAuthServerLaAcepta() throws Exception {
        String entidad = crearEntidad("Corporación del Reintento");
        String email = correoNuevo();
        AUTH.fallarProxima(502, "mail_not_sent", null);

        String cuerpo = invitar(entidad, email, null).getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(cuerpo, "$.id"));

        assertThat((String) JsonPath.read(cuerpo, "$.envio")).isEqualTo("ENVIANDO");
        assertThat(columna(id, "error")).isEqualTo("mail_not_sent");
        assertThat(columna(id, "intentos")).isEqualTo("1");
        assertThat(AUTH.invitacionesA(email)).isEmpty();

        envio.procesar();
        assertThat(AUTH.invitacionesA(email)).as("aún no toca: espera exponencial").isEmpty();

        adelantarReintento(id);
        envio.procesar();

        assertThat(AUTH.invitacionesA(email)).hasSize(1);
        assertThat(columna(id, "operacion")).isNull();
        assertThat(columna(id, "error")).isNull();
        assertThat(columna(id, "invitacion_id")).isEqualTo(AUTH.invitacionesA(email).getFirst().id());
    }

    @Test
    void un429RespetaElRetryAfterDeAuthServer() throws Exception {
        String entidad = crearEntidad("Corporación con Prisa");
        AUTH.fallarProxima(429, "too_many_requests", 600);

        String cuerpo = invitar(entidad, correoNuevo(), null).getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(cuerpo, "$.id"));

        Timestamp proximo = jdbc.queryForObject("SELECT proximo_intento FROM acceso_pendiente WHERE id = ?",
                Timestamp.class, id);
        assertThat(proximo.toInstant()).isAfter(Instant.now().plusSeconds(590));
        assertThat(columna(id, "error")).isEqualTo("too_many_requests");
        assertThat(columna(id, "operacion")).isEqualTo("INVITAR");
    }

    @Test
    void unRechazoDefinitivoNoSeReintentaYQuedaComoFallida() throws Exception {
        String entidad = crearEntidad("Corporación Rechazada");
        AUTH.fallarProxima(409, "username_in_use", null);

        String cuerpo = invitar(entidad, correoNuevo(), "Usuario Ocupado").getResponse().getContentAsString();

        assertThat((String) JsonPath.read(cuerpo, "$.envio")).isEqualTo("FALLIDA");
        assertThat((String) JsonPath.read(cuerpo, "$.error")).isEqualTo("username_in_use");
        assertThat(columna(UUID.fromString(JsonPath.read(cuerpo, "$.id")), "operacion")).isNull();
    }

    @Test
    void anularMientrasNoSeHaEnviadoNoLlegaNuncaAAuthServer() throws Exception {
        String entidad = crearEntidad("Corporación Arrepentida");
        String email = correoNuevo();
        AUTH.fallarProxima(503, "unavailable", null);
        String id = JsonPath.read(invitar(entidad, email, null).getResponse().getContentAsString(), "$.id");

        superAdmin.hacerConCsrf(delete(API + "/" + entidad + "/invitaciones/" + id));
        adelantarReintento(UUID.fromString(id));
        envio.procesar();

        assertThat(AUTH.invitacionesA(email)).isEmpty();
        assertThat(columna(UUID.fromString(id), "operacion")).isNull();
    }

    // --- Autorización, acceso cruzado y abuso ----------------------------------------------------------

    @Test
    void sinRolSuperadminTodaLaApiDeInvitacionesDa403() throws Exception {
        String entidad = crearEntidad("Corporación Protegida");
        String id = JsonPath.read(invitar(entidad, correoNuevo(), null).getResponse().getContentAsString(), "$.id");
        Persona miembro = Persona.nueva("Miembro", "hermano");
        datos.usuarioEn(miembro, UUID.fromString(entidad));
        Navegador otro = new Navegador(mvc, AUTH);
        otro.entrar(miembro);
        String ruta = API + "/" + entidad + "/invitaciones";

        List<MvcResult> resultados = List.of(
                otro.hacer(get(ruta)),
                otro.hacerConCsrf(post(ruta).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"" + correoNuevo() + "\"}")),
                otro.hacerConCsrf(post(ruta + "/" + id + "/reenviar")),
                otro.hacerConCsrf(delete(ruta + "/" + id)));

        for (MvcResult resultado : resultados) {
            assertThat(resultado.getResponse().getStatus()).isEqualTo(403);
            assertThat(error(resultado)).isEqualTo("sin_permiso");
        }
        assertThat(estado(id)).isEqualTo("PENDIENTE");
    }

    @Test
    void unaInvitacionDeOtraEntidadRespondeComoInexistente() throws Exception {
        String entidadA = crearEntidad("Corporación A de invitaciones");
        String entidadB = crearEntidad("Cofradía B de invitaciones");
        String deA = JsonPath.read(invitar(entidadA, correoNuevo(), null).getResponse().getContentAsString(), "$.id");

        MvcResult reenviar = superAdmin.hacerConCsrf(post(API + "/" + entidadB + "/invitaciones/" + deA + "/reenviar"));
        MvcResult anular = superAdmin.hacerConCsrf(delete(API + "/" + entidadB + "/invitaciones/" + deA));
        String listaB = superAdmin.hacer(get(API + "/" + entidadB + "/invitaciones")).getResponse().getContentAsString();

        assertThat(reenviar.getResponse().getStatus()).isEqualTo(404);
        assertThat(anular.getResponse().getStatus()).isEqualTo(404);
        assertThat(error(anular)).isEqualTo("no_encontrado");
        assertThat(listaB).doesNotContain(deA);
        assertThat(estado(deA)).isEqualTo("PENDIENTE");
    }

    @Test
    void unaEntidadInexistenteDa404() throws Exception {
        MvcResult respuesta = invitar(UUID.randomUUID().toString(), correoNuevo(), null);

        assertThat(respuesta.getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void pasadoElLimiteDeInvitacionesPorHoraResponde429() throws Exception {
        String entidad = crearEntidad("Corporación Masiva");
        UUID usuario = jdbc.queryForObject("SELECT id FROM usuario WHERE sub = ?", UUID.class, sofia.sub());
        for (int i = 0; i < 30; i++) {
            jdbc.update("""
                    INSERT INTO acceso_pendiente (id, entidad_id, email, perfiles, estado, creado_por, caduca)
                    VALUES (?, ?, ?, '{ADMINISTRADOR}', 'ANULADO', ?, now() + interval '1 day')
                    """, UUID.randomUUID(), UUID.fromString(entidad), correoNuevo(), usuario);
        }

        MvcResult respuesta = invitar(entidad, correoNuevo(), null);

        assertThat(respuesta.getResponse().getStatus()).isEqualTo(429);
        assertThat(error(respuesta)).isEqualTo("demasiadas_peticiones");
    }

    @Test
    void laInvitacionQuedaAuditadaSinElCorreo() throws Exception {
        String entidad = crearEntidad("Corporación Auditada");
        String email = correoNuevo();
        String id = JsonPath.read(invitar(entidad, email, null).getResponse().getContentAsString(), "$.id");

        String detalle = jdbc.queryForObject("""
                SELECT detalle::text FROM auditoria WHERE accion = 'invitacion.crear' AND recurso_id = ?
                """, String.class, id);
        assertThat(detalle).contains("ADMINISTRADOR").doesNotContain(email);
    }

    // --- Ayudas ----------------------------------------------------------------------------------------

    private String crearEntidad(String nombre) throws Exception {
        MvcResult creada = superAdmin.hacerConCsrf(post(API).contentType(MediaType.APPLICATION_JSON)
                .content("{\"tipo\": \"CORPORACION\", \"datos\": {\"nombre\": \"" + nombre + "\"}}"));
        assertThat(creada.getResponse().getStatus()).isEqualTo(201);
        return JsonPath.read(creada.getResponse().getContentAsString(), "$.entidad.id");
    }

    private MvcResult invitar(String entidad, String email, String nombre) throws Exception {
        String cuerpo = nombre == null
                ? "{\"email\": \"%s\"}".formatted(email)
                : "{\"email\": \"%s\", \"nombre\": \"%s\"}".formatted(email, nombre);
        return superAdmin.hacerConCsrf(post(API + "/" + entidad + "/invitaciones")
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private String estado(String id) {
        return columna(UUID.fromString(id), "estado");
    }

    private String columna(UUID id, String columna) {
        return jdbc.queryForObject("SELECT " + columna + "::text FROM acceso_pendiente WHERE id = ?", String.class, id);
    }

    private void adelantarReintento(UUID id) {
        jdbc.update("UPDATE acceso_pendiente SET proximo_intento = now() - interval '1 second' WHERE id = ?", id);
    }

    static String correoNuevo() {
        return "inv-" + UUID.randomUUID().toString().substring(0, 12) + "@example.test";
    }

    private static String error(MvcResult resultado) throws Exception {
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.error");
    }
}
