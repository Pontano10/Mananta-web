package es.mananta.calendario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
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

/** Calendario: gestión de eventos, visibilidad «solo cargos» en el portal, fechas y actos en uso (S22). */
class CalendarioIT extends PruebaAccesoCruzado {

    private static final String EVENTOS = "/api/calendario/eventos";
    private static final String PORTAL = "/api/portal/calendario";
    private static final String HERMANOS = "/api/censo/hermanos";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    /** Mes de referencia para las pruebas de rango, lejos de hoy para no chocar con «próximos». */
    private static final String MARZO_DESDE = "2030-03-01";
    private static final String MARZO_HASTA = "2030-03-31";

    private Navegador secretariaA;
    private Navegador secretariaB;
    private Navegador censoA;
    private Navegador censoB;

    @BeforeEach
    void preparar() throws Exception {
        AUTH.olvidarFallos();
        secretariaA = personaCon(entidadA, "CALENDARIO:EDITAR");
        secretariaB = personaCon(entidadB, "CALENDARIO:EDITAR");
        censoA = personaCon(entidadA, "CENSO:EDITAR");
        censoB = personaCon(entidadB, "CENSO:EDITAR");
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void unEventoSoloCargosNoLoVeUnHermanoSinCargo() throws Exception {
        String sinCargo = hermano(censoA, "Sincargo");
        Navegador hermano = hermanoCon(entidadA, sinCargo);
        Persona vocal = Persona.nueva("Vocal", "hermano");
        UUID usuarioVocal = hermanoConPersona(vocal, entidadA, hermano(censoA, "Vocal"));
        darPerfil(usuarioVocal, entidadA, perfilNuevo(entidadA, "Vocal de cultos"));
        Navegador conCargo = entrar(vocal, entidadA);
        Persona tesorera = Persona.nueva("Tesorera", "hermano");
        UUID usuarioTesorera = datos.usuarioEn(tesorera, entidadA);
        datos.perfil(usuarioTesorera, entidadA, "TESORERIA");
        Navegador perfilBase = entrar(tesorera, entidadA);

        LocalDate pronto = LocalDate.now(MADRID).plusDays(2);
        String junta = crear(secretariaA, evento("Junta de gobierno", "2030-03-10", "20:00", null, null, false,
                "SOLO_CARGOS"));
        String culto = crear(secretariaA, evento("Culto", "2030-03-12", "19:00", null, null, false, "TODOS"));
        String juntaPronto = crear(secretariaA, evento("Junta pronto", pronto.toString(), "20:00", null, null, false,
                "SOLO_CARGOS"));
        crear(secretariaA, evento("Convivencia pronto", pronto.plusDays(1).toString(), null, null, null, true, "TODOS"));

        assertThat(titulosMarzo(hermano)).containsExactly("Culto");
        assertThat(titulosMarzo(conCargo)).containsExactly("Junta de gobierno", "Culto");
        assertThat(titulosMarzo(perfilBase)).containsExactly("Junta de gobierno", "Culto");
        assertThat(proximos(hermano)).containsExactly("Convivencia pronto", "Culto");
        assertThat(proximos(conCargo)).containsExactly("Junta pronto", "Convivencia pronto", "Junta de gobierno");
        assertThat(estado(conCargo.hacer(get(PORTAL + "/" + junta)))).isEqualTo(200);
        assertThat(estado(hermano.hacer(get(PORTAL + "/" + culto)))).isEqualTo(200);

        // Por id, el «solo cargos» da la misma respuesta que algo que no existe.
        String esperado = null;
        for (String id : List.of(junta, juntaPronto, UUID.randomUUID().toString())) {
            MvcResult resultado = hermano.hacer(get(PORTAL + "/" + id));
            assertThat(estado(resultado)).as(id).isEqualTo(404);
            String cuerpo = cuerpo(resultado).replaceAll("\"instance\":\"[^\"]*\"", "");
            if (esperado == null) {
                esperado = cuerpo;
            }
            assertThat(cuerpo).as(id).isEqualTo(esperado);
        }
        // Un parámetro del navegador no cambia nada.
        assertThat(estado(hermano.hacer(get(PORTAL + "/" + junta).param("visibilidad", "SOLO_CARGOS")))).isEqualTo(404);

        // Los perfiles se miran en cada consulta: con un cargo lo ve; sin él, deja de verlo.
        UUID usuarioSinCargo = jdbc.queryForObject("SELECT usuario_id FROM membresia WHERE hermano_id = ?", UUID.class,
                UUID.fromString(sinCargo));
        UUID cargo = perfilNuevo(entidadA, "Mayordomo");
        darPerfil(usuarioSinCargo, entidadA, cargo);
        assertThat(titulosMarzo(hermano)).contains("Junta de gobierno");
        jdbc.update("DELETE FROM membresia_perfil WHERE perfil_id = ? AND membresia_id IN "
                + "(SELECT id FROM membresia WHERE usuario_id = ?)", cargo, usuarioSinCargo);
        assertThat(titulosMarzo(hermano)).doesNotContain("Junta de gobierno");

        // En Gestión se ven todos, marcados.
        assertThat((List<String>) JsonPath.read(cuerpo(secretariaA.hacer(get(EVENTOS).param("desde", MARZO_DESDE)
                .param("hasta", MARZO_HASTA))), "$[*].visibilidad")).containsExactly("SOLO_CARGOS", "TODOS");
    }

    // --- Acceso cruzado --------------------------------------------------------------------------

    @Test
    void losEventosDeUnaEntidadNoSeVenNiSeTocanDesdeOtra() throws Exception {
        String evento = crear(secretariaA, evento("Solo de A", "2030-03-05", "10:00", null, null, false, "TODOS"));
        Navegador enB = hermanoCon(entidadB, hermano(censoB, "DeB"));

        assertThat(titulosMarzo(enB)).doesNotContain("Solo de A");
        assertThat(estado(enB.hacer(get(PORTAL + "/" + evento)))).isEqualTo(404);

        String cambio = evento("Cambiado", "2030-03-05", "10:00", null, null, false, "TODOS");
        for (MvcResult resultado : List.of(
                secretariaB.hacer(get(EVENTOS + "/" + evento)),
                secretariaB.hacerConCsrf(json(put(EVENTOS + "/" + evento), cambio)),
                secretariaB.hacerConCsrf(post(EVENTOS + "/" + evento + "/cancelar")),
                secretariaB.hacerConCsrf(post(EVENTOS + "/" + evento + "/reactivar")),
                secretariaB.hacerConCsrf(delete(EVENTOS + "/" + evento)))) {
            assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(404);
        }
        assertThat((List<String>) JsonPath.read(cuerpo(secretariaB.hacer(get(EVENTOS).param("desde", MARZO_DESDE)
                .param("hasta", MARZO_HASTA))), "$[*].id")).doesNotContain(evento);
        assertThat((String) JsonPath.read(cuerpo(secretariaA.hacer(get(EVENTOS + "/" + evento))), "$.titulo"))
                .isEqualTo("Solo de A");

        // B no puede usar un tipo de acto de A, ni verlo en su lista.
        String actoA = actoNuevo(entidadA, "Culto de A");
        MvcResult conActo = secretariaB.hacerConCsrf(json(post(EVENTOS), conTipo(cambio, actoA)));
        assertThat(estado(conActo)).isEqualTo(422);
        assertThat(campo(conActo)).isEqualTo("tipoActoId");
        assertThat((List<String>) JsonPath.read(cuerpo(secretariaB.hacer(get("/api/calendario/tipos-acto"))), "$[*].id"))
                .doesNotContain(actoA);
    }

    @Test
    void conVariasEntidadesElPortalMuestraSoloLasDeLaActiva() throws Exception {
        crear(secretariaA, evento("Evento de A", "2030-03-02", "10:00", null, null, false, "TODOS"));
        String enB = crear(secretariaB, evento("Evento de B", "2030-03-02", "11:00", null, null, false, "TODOS"));
        Persona persona = Persona.nueva("En dos entidades", "hermano");
        datos.usuarioEn(persona, entidadA, entidadB);
        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(persona);

        cambiarEntidad(navegador, entidadA);
        assertThat(titulosMarzo(navegador)).contains("Evento de A").doesNotContain("Evento de B");
        assertThat(estado(navegador.hacer(get(PORTAL + "/" + enB)))).isEqualTo(404);
        cambiarEntidad(navegador, entidadB);
        assertThat(titulosMarzo(navegador)).contains("Evento de B").doesNotContain("Evento de A");
    }

    // --- Fechas ----------------------------------------------------------------------------------

    @Test
    void elRangoIncluyeLoQueSeSolapaYTodoElDiaOcupaSusDias() throws Exception {
        String triduo = crear(secretariaA, evento("Triduo", "2030-02-27", null, "2030-03-01", null, true, "TODOS"));
        crear(secretariaA, evento("Víspera", "2030-02-28", null, null, null, true, "TODOS"));
        crear(secretariaA, evento("Primera hora", "2030-03-01", "00:00", null, null, false, "TODOS"));
        crear(secretariaA, evento("Final de mes", "2030-03-31", "23:30", "2030-04-01", "01:00", false, "TODOS"));
        crear(secretariaA, evento("Abril", "2030-04-01", "10:00", null, null, false, "TODOS"));

        assertThat(titulosMarzo(secretariaA, EVENTOS)).containsExactly("Triduo", "Primera hora", "Final de mes");
        String detalle = cuerpo(secretariaA.hacer(get(EVENTOS + "/" + triduo)));
        assertThat((String) JsonPath.read(detalle, "$.fechaInicio")).isEqualTo("2030-02-27");
        assertThat((String) JsonPath.read(detalle, "$.fechaFin")).isEqualTo("2030-03-01");
        assertThat((Object) JsonPath.read(detalle, "$.horaInicio")).isNull();
        assertThat(utc("Triduo")).containsExactly("2030-02-26 23:00:00+00", "2030-03-01 23:00:00+00");
    }

    @Test
    void losCambiosDeHoraSeRespetan() throws Exception {
        // 2030-03-31: en Madrid se pasa de las 02:00 a las 03:00. 2030-10-27: de las 03:00 a las 02:00.
        String primavera = crear(secretariaA, evento("Primavera", "2030-03-31", "02:30", null, null, false, "TODOS"));
        crear(secretariaA, evento("Otoño", "2030-10-27", "02:30", "2030-10-27", "04:00", false, "TODOS"));
        crear(secretariaA, evento("Día del cambio", "2030-03-31", null, null, null, true, "TODOS"));

        assertThat((String) JsonPath.read(cuerpo(secretariaA.hacer(get(EVENTOS + "/" + primavera))), "$.horaInicio"))
                .startsWith("03:30");
        assertThat(utc("Primavera")).containsExactly("2030-03-31 01:30:00+00", "2030-03-31 01:30:00+00");
        assertThat(utc("Otoño")).containsExactly("2030-10-27 00:30:00+00", "2030-10-27 03:00:00+00");
        // El día del cambio dura 23 horas.
        assertThat(utc("Día del cambio")).containsExactly("2030-03-30 23:00:00+00", "2030-03-31 22:00:00+00");
    }

    @Test
    void losDatosYElRangoSeValidan() throws Exception {
        record Caso(String cuerpo, String campo) {
        }
        for (Caso caso : List.of(
                new Caso(evento(" ", "2030-03-01", "10:00", null, null, false, "TODOS"), "titulo"),
                new Caso(evento("X", "2030-03-01", null, null, null, false, "TODOS"), "horaInicio"),
                new Caso(evento("X", "2030-03-01", "10:00", null, "09:00", false, "TODOS"), "horaFin"),
                new Caso(evento("X", "2030-03-01", "10:00", null, "10:00", false, "TODOS"), "horaFin"),
                new Caso(evento("X", "2030-03-02", "10:00", "2030-03-01", "11:00", false, "TODOS"), "fechaFin"),
                new Caso(evento("X", "2030-03-01", "10:00", "2030-03-03", null, false, "TODOS"), "horaFin"),
                new Caso(evento("X", "2030-03-01", null, "2030-04-01", null, true, "TODOS"), "fechaFin"),
                new Caso(evento("X".repeat(151), "2030-03-01", "10:00", null, null, false, "TODOS"), "titulo"))) {
            MvcResult resultado = secretariaA.hacerConCsrf(json(post(EVENTOS), caso.cuerpo()));
            assertThat(estado(resultado)).as(caso.cuerpo()).isEqualTo(422);
            assertThat(campo(resultado)).as(caso.cuerpo()).isEqualTo(caso.campo());
        }
        // 31 días justos sí.
        crear(secretariaA, evento("Mes", "2030-03-01", null, "2030-03-31", null, true, "TODOS"));

        for (MockHttpServletRequestBuilder peticion : List.of(
                get(EVENTOS),
                get(EVENTOS).param("desde", "2030-03-10").param("hasta", "2030-03-09"),
                get(EVENTOS).param("desde", "2030-01-01").param("hasta", "2030-04-11"))) {
            assertThat(estado(secretariaA.hacer(peticion))).isEqualTo(422);
        }
        assertThat(estado(secretariaA.hacer(get(EVENTOS).param("desde", "2030-01-01").param("hasta", "2030-04-10"))))
                .isEqualTo(200);
    }

    // --- Cancelar, borrar y actos en uso ---------------------------------------------------------

    @Test
    void cancelarLoDejaVisibleYBorrarLoQuita() throws Exception {
        Navegador hermano = hermanoCon(entidadA, hermano(censoA, "Lector"));
        String evento = crear(secretariaA, evento("Salida", "2030-03-20", "18:00", null, "23:00", false, "TODOS"));

        MvcResult cancelado = secretariaA.hacerConCsrf(post(EVENTOS + "/" + evento + "/cancelar"));
        assertThat(estado(cancelado)).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(cuerpo(cancelado), "$.cancelado")).isTrue();
        assertThat(error(secretariaA.hacerConCsrf(post(EVENTOS + "/" + evento + "/cancelar")))).isEqualTo("estado_no_valido");
        assertThat((List<Boolean>) JsonPath.read(cuerpo(hermano.hacer(get(PORTAL).param("desde", MARZO_DESDE)
                .param("hasta", MARZO_HASTA))), "$[*].cancelado")).containsExactly(true);

        assertThat(estado(secretariaA.hacerConCsrf(post(EVENTOS + "/" + evento + "/reactivar")))).isEqualTo(200);
        assertThat(error(secretariaA.hacerConCsrf(post(EVENTOS + "/" + evento + "/reactivar")))).isEqualTo("estado_no_valido");

        assertThat(estado(secretariaA.hacerConCsrf(delete(EVENTOS + "/" + evento)))).isEqualTo(204);
        assertThat(estado(hermano.hacer(get(PORTAL + "/" + evento)))).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE recurso_id = ? AND accion LIKE 'evento.%'",
                Long.class, evento)).isEqualTo(4L);
    }

    @Test
    void unActoConEventosNoSeBorra() throws Exception {
        Navegador administrador = personaCon(entidadA, "CONFIGURACION:EDITAR");
        String acto = actoNuevo(entidadA, "Quinario");
        assertThat(primerActo(secretariaA)).isEqualTo(acto);
        String sinUso = JsonPath.read(cuerpo(administrador.hacerConCsrf(json(post("/api/entidad/actos"),
                "{\"nombre\": \"Acto sin uso\"}"))), "$.id");
        String evento = crear(secretariaA, conTipo(evento("Con acto", "2030-03-15", "12:00", null, null, false, "TODOS"),
                acto));
        assertThat((String) JsonPath.read(cuerpo(secretariaA.hacer(get(EVENTOS + "/" + evento))), "$.tipoActo.id"))
                .isEqualTo(acto);

        MvcResult enUso = administrador.hacerConCsrf(delete("/api/entidad/actos/" + acto));
        assertThat(estado(enUso)).isEqualTo(409);
        assertThat(error(enUso)).isEqualTo("en_uso");
        assertThat(estado(administrador.hacerConCsrf(delete("/api/entidad/actos/" + sinUso)))).isEqualTo(204);

        // Al borrar el evento, el acto queda libre.
        assertThat(estado(secretariaA.hacerConCsrf(delete(EVENTOS + "/" + evento)))).isEqualTo(204);
        assertThat(estado(administrador.hacerConCsrf(delete("/api/entidad/actos/" + acto)))).isEqualTo(204);
    }

    // --- Autorización ----------------------------------------------------------------------------

    @Test
    void conVerSeConsultaPeroNoSeEscribeYSinPermisoNiSeConsulta() throws Exception {
        String evento = crear(secretariaA, evento("Visible", "2030-03-08", "10:00", null, null, false, "TODOS"));
        Navegador lector = personaCon(entidadA, "CALENDARIO:VER");
        assertThat(estado(lector.hacer(get(EVENTOS).param("desde", MARZO_DESDE).param("hasta", MARZO_HASTA))))
                .isEqualTo(200);
        assertThat(estado(lector.hacer(get(EVENTOS + "/" + evento)))).isEqualTo(200);
        assertThat(estado(lector.hacerConCsrf(json(post(EVENTOS),
                evento("X", "2030-03-08", "10:00", null, null, false, "TODOS"))))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(post(EVENTOS + "/" + evento + "/cancelar")))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(delete(EVENTOS + "/" + evento)))).isEqualTo(403);

        // Sin permiso en el calendario: no entra en Gestión, pero su portal sí funciona.
        assertThat(estado(censoA.hacer(get(EVENTOS).param("desde", MARZO_DESDE).param("hasta", MARZO_HASTA))))
                .isEqualTo(403);
        assertThat(titulosMarzo(censoA)).contains("Visible");
    }

    @Test
    void conLaEntidadEnSoloLecturaNoSeEscribe() throws Exception {
        String evento = crear(secretariaA, evento("Fijo", "2030-03-08", "10:00", null, null, false, "TODOS"));
        datos.estadoEntidad(entidadA, "SOLO_LECTURA");
        try {
            MvcResult resultado = secretariaA.hacerConCsrf(post(EVENTOS + "/" + evento + "/cancelar"));
            assertThat(estado(resultado)).isEqualTo(409);
            assertThat(error(resultado)).isEqualTo("entidad_solo_lectura");
            assertThat(estado(secretariaA.hacer(get(EVENTOS + "/" + evento)))).isEqualTo(200);
        } finally {
            datos.estadoEntidad(entidadA, "ACTIVA");
        }
    }

    // --- Apoyo -----------------------------------------------------------------------------------

    private static String evento(String titulo, String fechaInicio, String horaInicio, String fechaFin, String horaFin,
            boolean todoElDia, String visibilidad) {
        return """
                {"titulo": "%s", "fechaInicio": "%s", "horaInicio": %s, "fechaFin": %s, "horaFin": %s,
                 "todoElDia": %s, "lugar": "Cuartel", "descripcion": "Línea 1\\nLínea 2", "visibilidad": "%s"}"""
                .formatted(titulo, fechaInicio, texto(horaInicio), texto(fechaFin), texto(horaFin), todoElDia,
                        visibilidad);
    }

    private static String conTipo(String cuerpo, String tipoActo) {
        return cuerpo.replaceFirst("\\{", "{\"tipoActoId\": \"" + tipoActo + "\", ");
    }

    private static String texto(String valor) {
        return valor == null ? "null" : "\"" + valor + "\"";
    }

    private String crear(Navegador navegador, String cuerpo) throws Exception {
        MvcResult resultado = navegador.hacerConCsrf(json(post(EVENTOS), cuerpo));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(201);
        return JsonPath.read(cuerpo(resultado), "$.id");
    }

    private static String primerActo(Navegador navegador) throws Exception {
        List<String> ids = JsonPath.read(cuerpo(navegador.hacer(get("/api/calendario/tipos-acto"))), "$[*].id");
        assertThat(ids).isNotEmpty();
        return ids.get(0);
    }

    private String actoNuevo(UUID entidad, String nombre) {
        UUID acto = UUID.randomUUID();
        jdbc.update("INSERT INTO tipo_acto (id, entidad_id, nombre, orden) VALUES (?, ?, ?, 0)", acto, entidad, nombre);
        return acto.toString();
    }

    private List<String> utc(String titulo) {
        return jdbc.queryForList("""
                SELECT to_char(inicio AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS') || '+00' AS i,
                       to_char(fin AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS') || '+00' AS f
                  FROM evento WHERE entidad_id = ? AND titulo = ?""", entidadA, titulo).stream()
                .flatMap(fila -> java.util.stream.Stream.of((String) fila.get("i"), (String) fila.get("f"))).toList();
    }

    private static List<String> titulosMarzo(Navegador navegador) throws Exception {
        return titulosMarzo(navegador, PORTAL);
    }

    private static List<String> titulosMarzo(Navegador navegador, String ruta) throws Exception {
        MvcResult resultado = navegador.hacer(get(ruta).param("desde", MARZO_DESDE).param("hasta", MARZO_HASTA));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(200);
        return JsonPath.read(cuerpo(resultado), "$[*].titulo");
    }

    private static List<String> proximos(Navegador navegador) throws Exception {
        MvcResult resultado = navegador.hacer(get(PORTAL + "/proximos"));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(200);
        return JsonPath.read(cuerpo(resultado), "$[*].titulo");
    }

    private String hermano(Navegador navegador, String nombre) throws Exception {
        MvcResult resultado = navegador.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba"}""".formatted(nombre)));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(201);
        return JsonPath.read(cuerpo(resultado), "$.id");
    }

    private UUID perfilNuevo(UUID entidad, String nombre) {
        UUID perfil = UUID.randomUUID();
        String codigo = "C_" + perfil.toString().substring(0, 8).toUpperCase();
        jdbc.update("INSERT INTO perfil (id, entidad_id, codigo, nombre, tipo, editable) VALUES (?, ?, ?, ?, 'CARGO', true)",
                perfil, entidad, codigo, nombre + " " + codigo);
        return perfil;
    }

    private void darPerfil(UUID usuario, UUID entidad, UUID perfil) {
        jdbc.update("""
                INSERT INTO membresia_perfil (membresia_id, perfil_id, entidad_id)
                SELECT m.id, ?, m.entidad_id FROM membresia m WHERE m.usuario_id = ? AND m.entidad_id = ?""",
                perfil, usuario, entidad);
    }

    /** Persona con acceso (solo perfil Hermano) vinculada a la ficha. */
    private Navegador hermanoCon(UUID entidad, String hermanoId) throws Exception {
        Persona persona = Persona.nueva("Hermano " + hermanoId.substring(0, 8), "hermano");
        hermanoConPersona(persona, entidad, hermanoId);
        return entrar(persona, entidad);
    }

    private UUID hermanoConPersona(Persona persona, UUID entidad, String hermanoId) {
        UUID usuario = datos.usuarioEn(persona, entidad);
        datos.perfil(usuario, entidad, "HERMANO");
        jdbc.update("UPDATE membresia SET hermano_id = ? WHERE usuario_id = ? AND entidad_id = ?",
                UUID.fromString(hermanoId), usuario, entidad);
        return usuario;
    }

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

    private static void cambiarEntidad(Navegador navegador, UUID entidad) throws Exception {
        MvcResult cambio = navegador.hacerConCsrf(json(put("/api/yo/entidad-activa"),
                "{\"entidadId\": \"" + entidad + "\"}"));
        assertThat(estado(cambio)).as(cuerpo(cambio)).isEqualTo(200);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder peticion, String cuerpo) {
        return peticion.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }

    private static int estado(MvcResult resultado) {
        return resultado.getResponse().getStatus();
    }

    private static String cuerpo(MvcResult resultado) throws Exception {
        return resultado.getResponse().getContentAsString();
    }

    private static String error(MvcResult resultado) throws Exception {
        return JsonPath.read(cuerpo(resultado), "$.error");
    }

    private static String campo(MvcResult resultado) throws Exception {
        List<String> campos = JsonPath.read(cuerpo(resultado), "$..campo");
        return campos.isEmpty() ? null : campos.get(0);
    }
}
