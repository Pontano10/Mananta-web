package es.mananta.suscripcion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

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
 * Planes, periodo de prueba y suscripción de las entidades (S38): solo el SuperAdmin gestiona planes y planes de
 * entidades; cada entidad ve solo su suscripción; la prueba vencida pasa sola a {@code ACTIVA}.
 */
class PlanesYSuscripcionIT extends PruebaAccesoCruzado {

    private static final String PLANES = "/api/plataforma/planes";
    private static final String CONFIGURACION = "/api/plataforma/suscripcion/configuracion";
    private static final String RESUMEN = "/api/plataforma/suscripciones";
    private static final String DE_LA_ENTIDAD = "/api/entidad/suscripcion";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    @Autowired
    FinDePrueba finDePrueba;

    Navegador superAdmin;

    @BeforeEach
    void preparar() throws Exception {
        superAdmin = new Navegador(mvc, AUTH);
        superAdmin.entrar(Persona.nueva("Sofía SuperAdmin", "superadmin"));
    }

    /** La configuración es una sola fila para toda la base: se deja como la deja la migración. */
    @AfterEach
    void restaurarConfiguracion() {
        jdbc.update("UPDATE suscripcion_configuracion SET dias_prueba = 30, plan_defecto_id = NULL WHERE id = 1");
    }

    // --- Autorización --------------------------------------------------------------------------------------

    @Test
    void sinRolSuperadminTodaLaApiDePlanesDa403() throws Exception {
        String plan = id(crearPlan("Plan " + sufijo(), TRES_TRAMOS));
        datos.perfil(usuarioDe(deA), entidadA, "ADMINISTRADOR");

        List<MvcResult> resultados = List.of(
                deA.hacer(get(PLANES)),
                deA.hacerConCsrf(json(post(PLANES), plan("Otro", TRES_TRAMOS))),
                deA.hacerConCsrf(json(put(PLANES + "/" + plan), plan("Cambiado", TRES_TRAMOS))),
                deA.hacerConCsrf(delete(PLANES + "/" + plan)),
                deA.hacer(get(CONFIGURACION)),
                deA.hacerConCsrf(json(put(CONFIGURACION), "{\"diasPrueba\": 5}")),
                deA.hacer(get(RESUMEN)),
                deA.hacer(get("/api/plataforma/entidades/" + entidadA + "/suscripcion")),
                deA.hacerConCsrf(json(put("/api/plataforma/entidades/" + entidadA + "/suscripcion"),
                        "{\"planId\": \"" + plan + "\"}")));
        for (MvcResult r : resultados) {
            assertThat(r.getResponse().getStatus()).isEqualTo(403);
        }
        assertThat(jdbc.queryForObject("SELECT nombre FROM plan WHERE id = ?::uuid", String.class, plan))
                .startsWith("Plan ");
        assertThat(jdbc.queryForList("SELECT plan_id FROM suscripcion_entidad WHERE entidad_id = ? AND plan_id IS NOT NULL",
                UUID.class, entidadA)).isEmpty();
    }

    @Test
    void cadaEntidadVeSoloSuSuscripcionYHaceFaltaVerLaConfiguracion() throws Exception {
        String plan = id(crearPlan("Plan " + sufijo(), TRES_TRAMOS));
        String otro = id(crearPlan("Plan " + sufijo(), "[{\"hastaHermanos\": null, \"importe\": 99}]"));
        asignar(entidadA, plan);
        asignar(entidadB, otro);
        datos.perfil(usuarioDe(deA), entidadA, "ADMINISTRADOR");
        datos.perfil(usuarioDe(deB), entidadB, "ADMINISTRADOR");

        MvcResult deAVe = deA.hacer(get(DE_LA_ENTIDAD));
        assertThat(deAVe.getResponse().getStatus()).isEqualTo(200);
        String cuerpo = deAVe.getResponse().getContentAsString();
        assertThat((String) JsonPath.read(cuerpo, "$.entidadId")).isEqualTo(entidadA.toString());
        assertThat((String) JsonPath.read(cuerpo, "$.cuota.planId")).isEqualTo(plan);
        assertThat(cuerpo).doesNotContain(entidadB.toString()).doesNotContain(otro);

        String deBVe = deB.hacer(get(DE_LA_ENTIDAD)).getResponse().getContentAsString();
        assertThat((String) JsonPath.read(deBVe, "$.entidadId")).isEqualTo(entidadB.toString());
        assertThat(deBVe).doesNotContain(plan);

        // Una persona sin CONFIGURACION:VER (solo hermano) no la ve.
        Persona hermano = Persona.nueva("Hermano de A", "hermano");
        UUID usuario = datos.usuarioEn(hermano, entidadA);
        datos.perfil(usuario, entidadA, "HERMANO");
        Navegador soloHermano = entrar(hermano, entidadA);
        assertThat(soloHermano.hacer(get(DE_LA_ENTIDAD)).getResponse().getStatus()).isEqualTo(403);
    }

    // --- Planes --------------------------------------------------------------------------------------------

    @Test
    void elSuperAdminCreaModificaYBorraPlanesYQuedaAuditado() throws Exception {
        String nombre = "Plan general " + sufijo();
        MvcResult creado = crearPlan(nombre, TRES_TRAMOS);
        assertThat(creado.getResponse().getStatus()).isEqualTo(201);
        String cuerpo = creado.getResponse().getContentAsString();
        String plan = JsonPath.read(cuerpo, "$.id");
        assertThat((List<Integer>) JsonPath.read(cuerpo, "$.tramos[*].hastaHermanos")).containsExactly(50, 150, null);
        assertThat((List<Double>) JsonPath.read(cuerpo, "$.tramos[*].importe")).containsExactly(15.0, 25.0, 40.0);
        assertThat((Integer) JsonPath.read(cuerpo, "$.entidades")).isZero();

        MvcResult repetido = crearPlan(nombre.toUpperCase(), TRES_TRAMOS);
        assertThat(repetido.getResponse().getStatus()).isEqualTo(409);
        assertThat(error(repetido)).isEqualTo("nombre_repetido");

        MvcResult cambiado = superAdmin.hacerConCsrf(json(put(PLANES + "/" + plan),
                plan(nombre + " bis", "[{\"hastaHermanos\": 10, \"importe\": 5}, {\"importe\": 7.5}]")));
        assertThat(cambiado.getResponse().getStatus()).isEqualTo(200);
        assertThat((List<Integer>) JsonPath.read(cambiado.getResponse().getContentAsString(),
                "$.tramos[*].hastaHermanos")).containsExactly(10, null);

        assertThat(superAdmin.hacerConCsrf(delete(PLANES + "/" + plan)).getResponse().getStatus()).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_tramo WHERE plan_id = ?::uuid", Long.class, plan))
                .isZero();
        assertThat(jdbc.queryForList("SELECT accion FROM auditoria WHERE recurso = 'plan' AND recurso_id = ? "
                + "ORDER BY instante", String.class, plan)).containsExactly("plan.crear", "plan.modificar", "plan.borrar");
        assertThat(superAdmin.hacerConCsrf(delete(PLANES + "/" + plan)).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void tramosMalFormadosSeRechazanCon422() throws Exception {
        String nombre = "Plan roto " + sufijo();
        for (String tramos : List.of("[]", "[{\"hastaHermanos\": 10, \"importe\": 5}]",
                "[{\"hastaHermanos\": 10, \"importe\": 5}, {\"hastaHermanos\": 5, \"importe\": 5}, {\"importe\": 1}]",
                "[{\"importe\": -1}]", "[{\"importe\": 1.234}]")) {
            MvcResult r = crearPlan(nombre, tramos);
            assertThat(r.getResponse().getStatus()).as(tramos).isEqualTo(422);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan WHERE nombre = ?", Long.class, nombre)).isZero();
    }

    @Test
    void unPlanEnUsoOPorDefectoNoSeBorra() throws Exception {
        String enUso = id(crearPlan("Plan " + sufijo(), TRES_TRAMOS));
        asignar(entidadA, enUso);
        MvcResult r = superAdmin.hacerConCsrf(delete(PLANES + "/" + enUso));
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat(error(r)).isEqualTo("en_uso");

        String porDefecto = id(crearPlan("Plan " + sufijo(), TRES_TRAMOS));
        configurar(10, porDefecto);
        MvcResult r2 = superAdmin.hacerConCsrf(delete(PLANES + "/" + porDefecto));
        assertThat(r2.getResponse().getStatus()).isEqualTo(409);
        assertThat(error(r2)).isEqualTo("en_uso");
        String lista = superAdmin.hacer(get(PLANES)).getResponse().getContentAsString();
        assertThat((List<Boolean>) JsonPath.read(lista, "$[?(@.id == '" + porDefecto + "')].porDefecto"))
                .containsExactly(true);
        assertThat((List<Integer>) JsonPath.read(lista, "$[?(@.id == '" + enUso + "')].entidades")).containsExactly(1);
    }

    // --- Alta, cuota y resumen -----------------------------------------------------------------------------

    @Test
    void elAltaTomaLosDiasDePruebaYElPlanPorDefecto() throws Exception {
        String plan = id(crearPlan("Plan " + sufijo(), TRES_TRAMOS));
        MvcResult configurado = configurar(10, plan);
        assertThat(configurado.getResponse().getStatus()).isEqualTo(200);
        assertThat(superAdmin.hacer(get(CONFIGURACION)).getResponse().getContentAsString())
                .contains("\"diasPrueba\":10").contains(plan);

        MvcResult alta = superAdmin.hacerConCsrf(json(post("/api/plataforma/entidades"), """
                {"tipo": "COFRADIA", "datos": {"nombre": "Cofradía %s", "inicioEjercicioMes": 1,
                 "inicioEjercicioDia": 1}}""".formatted(sufijo())));
        assertThat(alta.getResponse().getStatus()).as(alta.getResponse().getContentAsString()).isEqualTo(201);
        String id = JsonPath.read(alta.getResponse().getContentAsString(), "$.entidad.id");
        assertThat(LocalDate.parse(JsonPath.read(alta.getResponse().getContentAsString(), "$.entidad.finPrueba")))
                .isEqualTo(LocalDate.now(MADRID).plusDays(10));

        String suscripcion = superAdmin.hacer(get("/api/plataforma/entidades/" + id + "/suscripcion"))
                .getResponse().getContentAsString();
        assertThat((String) JsonPath.read(suscripcion, "$.estado")).isEqualTo("PRUEBA");
        assertThat((String) JsonPath.read(suscripcion, "$.cuota.planId")).isEqualTo(plan);
        assertThat((Integer) JsonPath.read(suscripcion, "$.cuota.hermanosActivos")).isZero();
        assertThat((Integer) JsonPath.read(suscripcion, "$.cuota.tramo")).isEqualTo(1);
        assertThat((Double) JsonPath.read(suscripcion, "$.cuota.importe")).isEqualTo(15.0);
        assertThat((Object) JsonPath.read(suscripcion, "$.activaDesde")).isNull();

        MvcResult diasMal = superAdmin.hacerConCsrf(json(put(CONFIGURACION), "{\"diasPrueba\": 0}"));
        assertThat(diasMal.getResponse().getStatus()).isEqualTo(422);
        MvcResult planMal = superAdmin.hacerConCsrf(json(put(CONFIGURACION),
                "{\"diasPrueba\": 5, \"planPorDefectoId\": \"" + UUID.randomUUID() + "\"}"));
        assertThat(planMal.getResponse().getStatus()).isEqualTo(422);
    }

    @Test
    void laCuotaSigueALosHermanosActivosYAlPlanDeLaEntidad() throws Exception {
        String plan = id(crearPlan("Plan " + sufijo(),
                "[{\"hastaHermanos\": 2, \"importe\": 10}, {\"hastaHermanos\": 3, \"importe\": 20}, {\"importe\": 30}]"));
        datos.perfil(usuarioDe(deA), entidadA, "ADMINISTRADOR");
        String sinPlan = superAdmin.hacer(get("/api/plataforma/entidades/" + entidadA + "/suscripcion"))
                .getResponse().getContentAsString();
        assertThat((Object) JsonPath.read(sinPlan, "$.cuota.importe")).isNull();

        MvcResult asignado = asignar(entidadA, plan);
        assertThat(asignado.getResponse().getStatus()).isEqualTo(200);
        Navegador censoA = personaCon(entidadA, "CENSO:EDITAR");
        for (int i = 0; i < 4; i++) {
            hermano(censoA, "Hermano " + i);
            String vista = deA.hacer(get(DE_LA_ENTIDAD)).getResponse().getContentAsString();
            assertThat((Integer) JsonPath.read(vista, "$.cuota.hermanosActivos")).isEqualTo(i + 1);
            assertThat((Double) JsonPath.read(vista, "$.cuota.importe")).isEqualTo(i < 2 ? 10.0 : i == 2 ? 20.0 : 30.0);
        }
        // Los hermanos de otra entidad no cuentan.
        hermano(personaCon(entidadB, "CENSO:EDITAR"), "De B");
        String vista = superAdmin.hacer(get("/api/plataforma/entidades/" + entidadA + "/suscripcion"))
                .getResponse().getContentAsString();
        assertThat((Integer) JsonPath.read(vista, "$.cuota.hermanosActivos")).isEqualTo(4);
        assertThat((List<Integer>) JsonPath.read(vista, "$.tramos[*].hastaHermanos")).containsExactly(2, 3, null);

        String resumen = superAdmin.hacer(get(RESUMEN)).getResponse().getContentAsString();
        assertThat((List<Double>) JsonPath.read(resumen, "$.entidades[?(@.id == '" + entidadA + "')].cuota.importe"))
                .containsExactly(30.0);

        assertThat(jdbc.queryForList("SELECT detalle->>'nuevo' FROM auditoria WHERE entidad_id = ? "
                + "AND accion = 'suscripcion.cambiar_plan'", String.class, entidadA)).hasSize(1);

        MvcResult quitado = superAdmin.hacerConCsrf(json(put("/api/plataforma/entidades/" + entidadA + "/suscripcion"),
                "{\"planId\": null}"));
        assertThat((Object) JsonPath.read(quitado.getResponse().getContentAsString(), "$.cuota.planId")).isNull();
        MvcResult inexistente = superAdmin.hacerConCsrf(json(put("/api/plataforma/entidades/" + entidadA
                + "/suscripcion"), "{\"planId\": \"" + UUID.randomUUID() + "\"}"));
        assertThat(inexistente.getResponse().getStatus()).isEqualTo(422);
        assertThat(superAdmin.hacer(get("/api/plataforma/entidades/" + UUID.randomUUID() + "/suscripcion"))
                .getResponse().getStatus()).isEqualTo(404);
    }

    // --- Fin de la prueba ----------------------------------------------------------------------------------

    @Test
    void laPruebaVencidaPasaSolaAActivaUnaSolaVez() {
        LocalDate hoy = LocalDate.now(MADRID);
        jdbc.update("UPDATE entidad SET estado = 'PRUEBA', fin_prueba = ? WHERE id = ?", hoy.minusDays(1), entidadA);
        jdbc.update("UPDATE entidad SET estado = 'PRUEBA', fin_prueba = ? WHERE id = ?", hoy, entidadB);
        // La tarea no corrió el día siguiente al fin (servidor parado): activa desde ese día igualmente (E9).
        UUID atrasada = datos.corporacion("Prueba atrasada " + UUID.randomUUID());
        jdbc.update("UPDATE entidad SET estado = 'PRUEBA', fin_prueba = ? WHERE id = ?", hoy.minusDays(10), atrasada);

        assertThat(finDePrueba.activarVencidas(hoy)).isPositive();
        assertThat(jdbc.queryForObject("SELECT activa_desde FROM suscripcion_entidad WHERE entidad_id = ?",
                LocalDate.class, atrasada)).isEqualTo(hoy.minusDays(9));

        assertThat(jdbc.queryForMap("SELECT estado, fin_prueba, motivo_estado FROM entidad WHERE id = ?", entidadA))
                .containsEntry("estado", "ACTIVA").containsEntry("motivo_estado", FinDePrueba.MOTIVO)
                .containsEntry("fin_prueba", null);
        assertThat(jdbc.queryForObject("SELECT activa_desde FROM suscripcion_entidad WHERE entidad_id = ?",
                LocalDate.class, entidadA)).isEqualTo(hoy);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE entidad_id = ? AND usuario_id IS NULL "
                + "AND accion = 'entidad.cambiar_estado' AND detalle->>'automatico' = 'true'", Long.class, entidadA))
                .isEqualTo(1);
        // La que acaba hoy sigue en prueba hasta mañana.
        assertThat(jdbc.queryForObject("SELECT estado FROM entidad WHERE id = ?", String.class, entidadB))
                .isEqualTo("PRUEBA");

        // Relanzar no cambia nada más.
        finDePrueba.activarVencidas(hoy);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE entidad_id = ? "
                + "AND accion = 'entidad.cambiar_estado'", Long.class, entidadA)).isEqualTo(1);

        // Al día siguiente, también B.
        finDePrueba.activarVencidas(hoy.plusDays(1));
        assertThat(jdbc.queryForObject("SELECT estado FROM entidad WHERE id = ?", String.class, entidadB))
                .isEqualTo("ACTIVA");
        assertThat(jdbc.queryForObject("SELECT activa_desde FROM suscripcion_entidad WHERE entidad_id = ?",
                LocalDate.class, entidadB)).isEqualTo(hoy.plusDays(1));
    }

    @Test
    void activarAManoFijaActivaDesdeYVolverAPruebaLoBorra() throws Exception {
        jdbc.update("UPDATE entidad SET estado = 'PRUEBA', fin_prueba = ? WHERE id = ?",
                LocalDate.now(MADRID).plusDays(5), entidadA);
        String api = "/api/plataforma/entidades/" + entidadA + "/estado";

        MvcResult activada = superAdmin.hacerConCsrf(json(post(api), "{\"estado\": \"ACTIVA\", \"motivo\": \"Pagó\"}"));
        assertThat(activada.getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT activa_desde FROM suscripcion_entidad WHERE entidad_id = ?",
                LocalDate.class, entidadA)).isEqualTo(LocalDate.now(MADRID));

        superAdmin.hacerConCsrf(json(post(api), "{\"estado\": \"PRUEBA\", \"motivo\": \"Amplía la prueba\", "
                + "\"finPrueba\": \"" + LocalDate.now(MADRID).plusDays(3) + "\"}"));
        assertThat(jdbc.queryForObject("SELECT activa_desde FROM suscripcion_entidad WHERE entidad_id = ?",
                LocalDate.class, entidadA)).isNull();
    }

    // --- Utilidades ----------------------------------------------------------------------------------------

    private static final String TRES_TRAMOS = """
            [{"hastaHermanos": 50, "importe": 15}, {"hastaHermanos": 150, "importe": 25.00},
             {"hastaHermanos": null, "importe": 40}]""";

    private MvcResult crearPlan(String nombre, String tramos) throws Exception {
        return superAdmin.hacerConCsrf(json(post(PLANES), plan(nombre, tramos)));
    }

    private MvcResult asignar(UUID entidad, String plan) throws Exception {
        return superAdmin.hacerConCsrf(json(put("/api/plataforma/entidades/" + entidad + "/suscripcion"),
                "{\"planId\": \"" + plan + "\"}"));
    }

    private MvcResult configurar(int dias, String plan) throws Exception {
        return superAdmin.hacerConCsrf(json(put(CONFIGURACION),
                "{\"diasPrueba\": " + dias + ", \"planPorDefectoId\": \"" + plan + "\"}"));
    }

    private String hermano(Navegador navegador, String nombre) throws Exception {
        MvcResult r = navegador.hacerConCsrf(json(post("/api/censo/hermanos"),
                "{\"nombre\": \"" + nombre + "\", \"apellido1\": \"Prueba\"}"));
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return JsonPath.read(r.getResponse().getContentAsString(), "$.id");
    }

    private Navegador personaCon(UUID entidad, String... permisos) throws Exception {
        String codigo = "P_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        UUID perfil = UUID.randomUUID();
        jdbc.update("INSERT INTO perfil (id, entidad_id, codigo, nombre, tipo, editable) "
                + "VALUES (?, ?, ?, ?, 'PERSONALIZADO', true)", perfil, entidad, codigo, codigo);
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

    private UUID usuarioDe(Navegador navegador) throws Exception {
        return UUID.fromString(JsonPath.read(navegador.hacer(get("/api/yo")).getResponse().getContentAsString(),
                "$.usuario.id"));
    }

    private static String plan(String nombre, String tramos) {
        return "{\"nombre\": \"" + nombre + "\", \"tramos\": " + tramos + "}";
    }

    private static String id(MvcResult resultado) throws Exception {
        assertThat(resultado.getResponse().getStatus()).as(resultado.getResponse().getContentAsString()).isEqualTo(201);
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.id");
    }

    private static String error(MvcResult resultado) throws Exception {
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.error");
    }

    private static String sufijo() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder peticion, String cuerpo) {
        return peticion.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }
}
