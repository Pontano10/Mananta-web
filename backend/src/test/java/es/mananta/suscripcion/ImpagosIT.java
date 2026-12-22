package es.mananta.suscripcion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/**
 * Impago y suspensión de las entidades (S40): una cuota devuelta abre el impago y avisa a los Administradores; al
 * acabar la gracia la entidad pasa a solo lectura (una vez); el SuperAdmin puede suspenderla; al pagar se reactiva si
 * el bloqueo vino del impago. La base no se vacía entre pruebas: todo se filtra por la entidad de cada prueba.
 */
class ImpagosIT extends PruebaAccesoCruzado {

    private static final String IMPAGOS = "/api/plataforma/impagos";
    private static final String CUOTAS = "/api/plataforma/cobros/cuotas";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    @Autowired
    ImpagosService impagos;

    Navegador superAdmin;
    Persona adminA;
    LocalDate hoy;

    @BeforeEach
    void preparar() throws Exception {
        superAdmin = new Navegador(mvc, AUTH);
        superAdmin.entrar(Persona.nueva("Sofía SuperAdmin", "superadmin"));
        hoy = LocalDate.now(MADRID);
        adminA = Persona.nueva("Ana Administradora", "hermano");
        datos.perfil(datos.usuarioEn(adminA, entidadA), entidadA, "ADMINISTRADOR");
        // La persona de A no es Administradora: no debe recibir los avisos.
        datos.perfil(usuarioDe(deA), entidadA, "TESORERIA");
    }

    /**
     * La configuración es una fila global: se deja como estaba. Los avisos encolados se quitan para no llenar el lote
     * de envío de otras pruebas (la cola es común).
     */
    @AfterEach
    void restaurar() {
        jdbc.update("UPDATE suscripcion_configuracion SET impago_dias_gracia = 30, impago_dias_aviso = 7 WHERE id = 1");
        jdbc.update("DELETE FROM correo_saliente WHERE entidad_id IN (?, ?) AND estado = 'PENDIENTE'", entidadA, entidadB);
    }

    // --- Autorización y acceso cruzado ---------------------------------------------------------------------

    @Test
    void sinRolSuperadminLaApiDeImpagosDa403() throws Exception {
        Navegador admin = entrar(adminA, entidadA);
        List<MvcResult> resultados = List.of(
                admin.hacer(get(IMPAGOS)),
                admin.hacer(get(IMPAGOS + "/configuracion")),
                admin.hacerConCsrf(json(put(IMPAGOS + "/configuracion"), "{\"diasGracia\": 1, \"diasAviso\": 0}")),
                admin.hacerConCsrf(json(post(IMPAGOS + "/" + UUID.randomUUID() + "/suspension"),
                        "{\"motivo\": \"x\"}")));
        for (MvcResult r : resultados) {
            assertThat(r.getResponse().getStatus()).as(r.getRequest().getRequestURI()).isEqualTo(403);
        }
        assertThat(impagos.configuracion().diasGracia()).isEqualTo(30);
    }

    @Test
    void cadaEntidadVeSoloSuImpago() throws Exception {
        cuotaDevuelta(entidadA, hoy.minusDays(3));
        impagos.revisar(entidadA, hoy);
        Persona adminB = Persona.nueva("Bea Administradora", "hermano");
        datos.perfil(datos.usuarioEn(adminB, entidadB), entidadB, "ADMINISTRADOR");

        String a = cuerpo(entrar(adminA, entidadA).hacer(get("/api/entidad/suscripcion")));
        assertThat((Integer) JsonPath.read(a, "$.impago.cuotas")).isEqualTo(1);
        assertThat((String) JsonPath.read(a, "$.impago.limite")).isEqualTo(hoy.plusDays(30).toString());
        String b = cuerpo(entrar(adminB, entidadB).hacer(get("/api/entidad/suscripcion")));
        assertThat((Object) JsonPath.read(b, "$.impago")).isNull();
        assertThat(b).doesNotContain(entidadA.toString());

        Persona hermano = Persona.nueva("Hermano de A", "hermano");
        datos.perfil(datos.usuarioEn(hermano, entidadA), entidadA, "HERMANO");
        assertThat(entrar(hermano, entidadA).hacer(get("/api/entidad/suscripcion")).getResponse().getStatus())
                .isEqualTo(403);
    }

    // --- Avisos ----------------------------------------------------------------------------------------------

    @Test
    void unaDevolucionAbreElImpagoYAvisaSoloALosAdministradoresUnaVez() {
        cuotaDevuelta(entidadA, hoy.minusDays(1));
        impagos.revisar(entidadA, hoy);
        impagos.revisar(entidadA, hoy);

        assertThat(jdbc.queryForList("SELECT estado FROM suscripcion_impago WHERE entidad_id = ?", String.class,
                entidadA)).containsExactly("ABIERTO");
        assertThat(correos("%: hay una cuota%")).containsExactly(adminA.email().toLowerCase());
        String texto = jdbc.queryForObject("SELECT cuerpo_texto FROM correo_saliente WHERE entidad_id = ?",
                String.class, entidadA);
        assertThat(texto).contains("25,00 €").contains(TextosImpago.fecha(hoy.plusDays(30)));
        assertThat(estado(entidadA)).isEqualTo("ACTIVA");
        assertThat(acciones()).containsExactlyInAnyOrder("suscripcion_impago.abrir", "suscripcion_impago.aviso");
        // B no tiene deuda: nada.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM suscripcion_impago WHERE entidad_id = ?", Long.class,
                entidadB)).isZero();
    }

    @Test
    void elRecordatorioSeRepiteCadaNDiasYCeroLoApaga() throws Exception {
        cuotaDevuelta(entidadA, hoy);
        impagos.revisar(entidadA, hoy);
        impagos.revisar(entidadA, hoy.plusDays(6));
        assertThat(correos("%: recordatorio%")).isEmpty();
        impagos.revisar(entidadA, hoy.plusDays(7));
        assertThat(correos("%: recordatorio%")).hasSize(1);

        MvcResult mal = superAdmin.hacerConCsrf(json(put(IMPAGOS + "/configuracion"),
                "{\"diasGracia\": 0, \"diasAviso\": 0}"));
        assertThat(mal.getResponse().getStatus()).isEqualTo(422);
        MvcResult bien = superAdmin.hacerConCsrf(json(put(IMPAGOS + "/configuracion"),
                "{\"diasGracia\": 60, \"diasAviso\": 0}"));
        assertThat(bien.getResponse().getStatus()).as(cuerpo(bien)).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(superAdmin.hacer(get(IMPAGOS + "/configuracion"))), "$.diasAviso"))
                .isZero();
        impagos.revisar(entidadA, hoy.plusDays(20));
        assertThat(correos("%: recordatorio%")).hasSize(1);
    }

    // --- Solo lectura, suspensión y reactivación ------------------------------------------------------------

    @Test
    void alAcabarLaGraciaPasaASoloLecturaUnaVezYPagarLaReactiva() throws Exception {
        UUID cuota = cuotaDevuelta(entidadA, hoy.minusDays(30));
        impagos.revisar(entidadA, hoy.minusDays(30));
        impagos.revisar(entidadA, hoy);
        assertThat(estado(entidadA)).isEqualTo("SOLO_LECTURA");
        assertThat(correos("% está en solo lectura%")).containsExactly(adminA.email().toLowerCase());
        // Escribir da 409 entidad_solo_lectura.
        MvcResult escribir = entrar(adminA, entidadA).hacerConCsrf(json(post("/api/censo/hermanos"),
                "{\"nombre\": \"X\", \"apellidos\": \"Y\"}"));
        assertThat(escribir.getResponse().getStatus()).isEqualTo(409);
        // La SPA lo sabe por /api/yo para avisar en todas las pantallas (E9).
        assertThat((String) JsonPath.read(cuerpo(entrar(adminA, entidadA).hacer(get("/api/yo"))),
                "$.entidadActiva.estado")).isEqualTo("SOLO_LECTURA");

        // El SuperAdmin la reactiva a mano: la revisión no la vuelve a bloquear.
        datos.estadoEntidad(entidadA, "ACTIVA");
        impagos.revisar(entidadA, hoy.plusDays(1));
        assertThat(estado(entidadA)).isEqualTo("ACTIVA");

        // Vuelve a bloquearse a mano y paga: se reactiva sola solo si el bloqueo lo puso el impago.
        datos.estadoEntidad(entidadA, "SOLO_LECTURA");
        MvcResult cobro = superAdmin.hacerConCsrf(json(post(CUOTAS + "/" + cuota + "/cobro"),
                "{\"fecha\": \"" + hoy + "\"}"));
        assertThat(cobro.getResponse().getStatus()).as(cuerpo(cobro)).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT reactivada FROM suscripcion_impago WHERE entidad_id = ?",
                Boolean.class, entidadA)).isTrue();
        assertThat(estado(entidadA)).isEqualTo("ACTIVA");
        assertThat(correos("%: cuota de Mananta pagada, la entidad%")).hasSize(1);
        assertThat(jdbc.queryForList("SELECT detalle->>'nuevo' FROM auditoria WHERE entidad_id = ? AND accion = "
                + "'entidad.cambiar_estado' ORDER BY instante", String.class, entidadA))
                .containsExactly("SOLO_LECTURA", "ACTIVA");
    }

    @Test
    void bloqueadaAManoAntesDelImpagoSeQuedaComoEstabaAlPagar() throws Exception {
        datos.estadoEntidad(entidadA, "SOLO_LECTURA");
        UUID cuota = cuotaDevuelta(entidadA, hoy.minusDays(40));
        impagos.revisar(entidadA, hoy.minusDays(40));
        impagos.revisar(entidadA, hoy);
        assertThat(jdbc.queryForObject("SELECT bloqueo_automatico FROM suscripcion_impago WHERE entidad_id = ?",
                Boolean.class, entidadA)).isFalse();
        assertThat(correos("%solo lectura%")).isEmpty();

        superAdmin.hacerConCsrf(json(post(CUOTAS + "/" + cuota + "/anulacion"), "{\"motivo\": \"Condonada\"}"));
        assertThat(jdbc.queryForList("SELECT estado FROM suscripcion_impago WHERE entidad_id = ?", String.class,
                entidadA)).containsExactly("RESUELTO");
        assertThat(estado(entidadA)).isEqualTo("SOLO_LECTURA");
        assertThat(correos("%: cuota de Mananta pagada")).hasSize(1);
    }

    @Test
    void elSuperAdminSuspendeDesdeElPanelYAlPagarSeReactiva() throws Exception {
        UUID cuota = cuotaDevuelta(entidadA, hoy.minusDays(5));
        cuotaDevuelta(entidadB, hoy.minusDays(2));
        impagos.revisar(entidadA, hoy);
        impagos.revisar(entidadB, hoy);

        String lista = cuerpo(superAdmin.hacer(get(IMPAGOS)));
        List<String> deA = JsonPath.read(lista, "$[?(@.entidadId == '" + entidadA + "')].id");
        assertThat(deA).hasSize(1);
        assertThat((List<String>) JsonPath.read(lista, "$[?(@.entidadId == '" + entidadA + "')].entidad"))
                .containsExactly("Corporación A de prueba");
        String impago = deA.getFirst();

        MvcResult suspendida = superAdmin.hacerConCsrf(json(post(IMPAGOS + "/" + impago + "/suspension"),
                "{\"motivo\": \"Sin respuesta\"}"));
        assertThat(suspendida.getResponse().getStatus()).as(cuerpo(suspendida)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(suspendida), "$.estadoEntidad")).isEqualTo("SUSPENDIDA");
        assertThat(estado(entidadA)).isEqualTo("SUSPENDIDA");
        assertThat(estado(entidadB)).isEqualTo("ACTIVA");
        assertThat(correos("% está suspendida%")).containsExactly(adminA.email().toLowerCase());
        assertThat(error(superAdmin.hacerConCsrf(json(post(IMPAGOS + "/" + impago + "/suspension"),
                "{\"motivo\": \"Otra vez\"}")))).isEqualTo("entidad_ya_suspendida");
        assertThat(superAdmin.hacerConCsrf(json(post(IMPAGOS + "/" + UUID.randomUUID() + "/suspension"),
                "{\"motivo\": \"x\"}")).getResponse().getStatus()).isEqualTo(404);
        // Suspendida: sin recordatorios.
        impagos.revisar(entidadA, hoy.plusDays(10));
        assertThat(correos("%: recordatorio%")).isEmpty();

        superAdmin.hacerConCsrf(json(post(CUOTAS + "/" + cuota + "/cobro"), "{\"fecha\": \"" + hoy + "\"}"));
        assertThat(estado(entidadA)).isEqualTo("ACTIVA");
        assertThat(error(superAdmin.hacerConCsrf(json(post(IMPAGOS + "/" + impago + "/suspension"),
                "{\"motivo\": \"Tarde\"}")))).isEqualTo("impago_no_abierto");
        // Los datos siguen ahí.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM suscripcion_cuota WHERE entidad_id = ?", Long.class,
                entidadA)).isEqualTo(1);
    }

    @Test
    void unaCuotaQueSeVuelveACobrarSigueContandoComoDeuda() throws Exception {
        UUID cuota = cuotaDevuelta(entidadA, hoy.minusDays(2));
        impagos.revisar(entidadA, hoy);
        superAdmin.hacerConCsrf(post(CUOTAS + "/" + cuota + "/reintento"));
        assertThat(jdbc.queryForList("SELECT estado FROM suscripcion_impago WHERE entidad_id = ?", String.class,
                entidadA)).containsExactly("ABIERTO");
        assertThat(impagos.revisarTodas(hoy)).isPositive();
    }

    // --- Estabilización E9 ----------------------------------------------------------------------------------------

    @Test
    void unaDevolucionAnotadaTardeDaElPlazoCompletoDesdeElAviso() {
        cuotaDevuelta(entidadA, hoy.minusDays(40));
        impagos.revisar(entidadA, hoy);
        assertThat(estado(entidadA)).isEqualTo("ACTIVA");
        assertThat(correos("%: hay una cuota%")).hasSize(1);
        assertThat(jdbc.queryForMap("SELECT inicio, gracia_desde FROM suscripcion_impago WHERE entidad_id = ?",
                entidadA)).containsEntry("inicio", java.sql.Date.valueOf(hoy.minusDays(40)))
                .containsEntry("gracia_desde", java.sql.Date.valueOf(hoy));
        impagos.revisar(entidadA, hoy.plusDays(29));
        assertThat(estado(entidadA)).isEqualTo("ACTIVA");
        impagos.revisar(entidadA, hoy.plusDays(30));
        assertThat(estado(entidadA)).isEqualTo("SOLO_LECTURA");
    }

    @Test
    void unaSuspensionManualPosteriorNoSeDeshaceAlPagar() throws Exception {
        UUID cuota = cuotaDevuelta(entidadA, hoy);
        impagos.revisar(entidadA, hoy);
        String impago = jdbc.queryForObject("SELECT id::text FROM suscripcion_impago WHERE entidad_id = ?",
                String.class, entidadA);
        superAdmin.hacerConCsrf(json(post(IMPAGOS + "/" + impago + "/suspension"), "{\"motivo\": \"Sin respuesta\"}"));
        assertThat(estado(entidadA)).isEqualTo("SUSPENDIDA");

        // El SuperAdmin la reactiva y luego la suspende por otro motivo desde la ficha de la entidad.
        String api = "/api/plataforma/entidades/" + entidadA + "/estado";
        assertThat(superAdmin.hacerConCsrf(json(post(api), "{\"estado\": \"ACTIVA\", \"motivo\": \"Acuerdo\"}"))
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(superAdmin.hacerConCsrf(json(post(api), "{\"estado\": \"SUSPENDIDA\", \"motivo\": \"Otro\"}"))
                .getResponse().getStatus()).isEqualTo(200);

        superAdmin.hacerConCsrf(json(post(CUOTAS + "/" + cuota + "/cobro"), "{\"fecha\": \"" + hoy + "\"}"));
        assertThat(jdbc.queryForList("SELECT estado FROM suscripcion_impago WHERE entidad_id = ?", String.class,
                entidadA)).containsExactly("RESUELTO");
        assertThat(estado(entidadA)).isEqualTo("SUSPENDIDA");
        assertThat(correos("%: cuota de Mananta pagada")).hasSize(1);
    }

    @Test
    void suspendidaPorElImpagoSeReactivaTambienSiLaDeudaSeAnula() throws Exception {
        UUID cuota = cuotaDevuelta(entidadA, hoy);
        impagos.revisar(entidadA, hoy);
        String impago = jdbc.queryForObject("SELECT id::text FROM suscripcion_impago WHERE entidad_id = ?",
                String.class, entidadA);
        superAdmin.hacerConCsrf(json(post(IMPAGOS + "/" + impago + "/suspension"), "{\"motivo\": \"Sin respuesta\"}"));
        superAdmin.hacerConCsrf(json(post(CUOTAS + "/" + cuota + "/anulacion"), "{\"motivo\": \"Condonada\"}"));
        assertThat(estado(entidadA)).isEqualTo("ACTIVA");
    }

    @Test
    void elAsuntoDelAvisoLlevaElNombreDeLaEntidadYElPluralCorrecto() {
        cuotaDevuelta(entidadA, hoy);
        impagos.revisar(entidadA, hoy);
        assertThat(correos("Corporación A de prueba: hay una cuota%")).hasSize(1);
        String texto = jdbc.queryForObject("SELECT cuerpo_texto FROM correo_saliente WHERE entidad_id = ?",
                String.class, entidadA);
        assertThat(texto).contains("1 cuota de Mananta").doesNotContain("cuota(s)");
    }

    // --- Auxiliares -----------------------------------------------------------------------------------------------

    private UUID cuotaDevuelta(UUID entidad, LocalDate devuelta) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO suscripcion_cuota (id, entidad_id, mes, importe, plan_nombre, tramo, hermanos, estado,
                                               motivo, devuelta_el)
                VALUES (?, ?, ?, ?, 'Básico', 1, 10, 'DEVUELTA', 'AM04', ?)""",
                id, entidad, devuelta.withDayOfMonth(1), new BigDecimal("25.00"), devuelta);
        return id;
    }

    private String estado(UUID entidad) {
        return jdbc.queryForObject("SELECT estado FROM entidad WHERE id = ?", String.class, entidad);
    }

    private List<String> correos(String asunto) {
        return jdbc.queryForList("SELECT destinatario FROM correo_saliente WHERE entidad_id = ? AND asunto LIKE ?",
                String.class, entidadA, asunto);
    }

    private List<String> acciones() {
        return jdbc.queryForList("SELECT accion FROM auditoria WHERE entidad_id = ? AND recurso = 'suscripcion_impago'"
                + " ORDER BY instante", String.class, entidadA);
    }

    private UUID usuarioDe(Navegador navegador) throws Exception {
        return UUID.fromString(JsonPath.read(cuerpo(navegador.hacer(get("/api/yo"))), "$.usuario.id"));
    }

    private static String cuerpo(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static String error(MvcResult r) throws Exception {
        return JsonPath.read(cuerpo(r), "$.error");
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder peticion, String cuerpo) {
        return peticion.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }
}
