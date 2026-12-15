package es.mananta.censo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Altas, bajas, reingresos, antigüedad y renumeración (S16). */
class AltasBajasIT extends PruebaAccesoCruzado {

    private static final String HERMANOS = "/api/censo/hermanos";
    private static final String RENUMERACION = "/api/censo/renumeracion";
    private static final String REGLA = "/api/entidad/configuracion/antiguedad";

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
        gestorA = personaCon(entidadA, "CENSO:EDITAR", "ACCESOS:EDITAR", "CONFIGURACION:EDITAR");
        gestorB = personaCon(entidadB, "CENSO:EDITAR", "ACCESOS:EDITAR", "CONFIGURACION:EDITAR");
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void unReingresoSumaLaAntiguedadSegunLaReglaDeLaEntidad() throws Exception {
        String id = crear(gestorA, "Reingresa", 1, "2000-01-01");
        assertThat(estado(baja(gestorA, id, "2010-01-01", "VOLUNTARIA"))).isEqualTo(200);
        MvcResult reingreso = reingreso(gestorA, id, "2020-01-01");

        assertThat(reingreso.getResponse().getStatus()).isEqualTo(200);
        String ficha = cuerpo(reingreso);
        assertThat((String) JsonPath.read(ficha, "$.estado")).isEqualTo("ACTIVO");
        assertThat((String) JsonPath.read(ficha, "$.fechaAlta")).isEqualTo("2020-01-01");
        assertThat((Integer) JsonPath.read(ficha, "$.numero")).as("conserva su número").isEqualTo(1);
        assertThat((List<?>) JsonPath.read(ficha, "$.periodos")).hasSize(2);
        assertThat((String) JsonPath.read(ficha, "$.antiguedad.desde")).as("por defecto, solo el periodo actual")
                .isEqualTo("2020-01-01");

        assertThat(estado(gestorA.hacerConCsrf(json(put(REGLA), "{\"regla\": \"SUMA_PERIODOS\"}")))).isEqualTo(200);
        String sumada = cuerpo(gestorA.hacer(get(HERMANOS + "/" + id)));
        // Diez años de alta (3653 días) antes del reingreso.
        assertThat((String) JsonPath.read(sumada, "$.antiguedad.desde"))
                .isEqualTo(LocalDate.of(2020, 1, 1).minusDays(3653).toString());

        assertThat(estado(gestorA.hacerConCsrf(json(put(REGLA), "{\"regla\": \"PRIMERA_ALTA\"}")))).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(gestorA.hacer(get(HERMANOS + "/" + id))), "$.antiguedad.desde"))
                .isEqualTo("2000-01-01");
        assertThat((String) JsonPath.read(cuerpo(gestorA.hacer(get("/api/entidad/configuracion"))), "$.reglaAntiguedad"))
                .isEqualTo("PRIMERA_ALTA");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE accion = 'entidad.regla_antiguedad'"
                + " AND entidad_id = ?", Long.class, entidadA)).isEqualTo(2);
    }

    @Test
    void cambiarLaReglaReordenaElCensoPorAntiguedad() throws Exception {
        String veterano = crear(gestorA, "Veterano", 1, "1990-01-01");
        crear(gestorA, "Medio", 2, "2005-01-01");
        baja(gestorA, veterano, "2000-01-01", "IMPAGO");
        reingreso(gestorA, veterano, "2015-01-01");

        assertThat(nombresPorAntiguedad()).containsExactly("Medio", "Veterano");
        gestorA.hacerConCsrf(json(put(REGLA), "{\"regla\": \"PRIMERA_ALTA\"}"));
        assertThat(nombresPorAntiguedad()).containsExactly("Veterano", "Medio");
    }

    @Test
    void elHistorialConservaCadaAltaYBajaConSuMotivo() throws Exception {
        String id = crear(gestorA, "Historia", 1, "2001-02-03");
        baja(gestorA, id, "2003-04-05", "IMPAGO");
        reingreso(gestorA, id, "2004-01-01");
        baja(gestorA, id, "2006-01-01", "OTRO");

        String periodos = cuerpo(gestorA.hacer(get(HERMANOS + "/" + id + "/periodos")));

        assertThat((List<String>) JsonPath.read(periodos, "$[*].fechaAlta")).containsExactly("2001-02-03", "2004-01-01");
        assertThat((List<String>) JsonPath.read(periodos, "$[*].motivoBaja")).containsExactly("IMPAGO", "OTRO");
        String ficha = cuerpo(gestorA.hacer(get(HERMANOS + "/" + id)));
        assertThat((String) JsonPath.read(ficha, "$.estado")).isEqualTo("BAJA");
        assertThat((String) JsonPath.read(ficha, "$.fechaBaja")).isEqualTo("2006-01-01");
        assertThat((String) JsonPath.read(ficha, "$.motivoBaja")).isEqualTo("OTRO");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE accion IN ('hermano.baja', 'hermano.reingreso')"
                + " AND recurso_id = ?", Long.class, id)).isEqualTo(3);
    }

    // --- Reglas de las bajas y los reingresos ----------------------------------------------------

    @Test
    void noSeDaDeBajaDosVecesNiSeReingresaAQuienEstaDeAlta() throws Exception {
        String id = crear(gestorA, "Dos veces", 1, "2010-01-01");

        assertThat(error(reingreso(gestorA, id, "2011-01-01"))).isEqualTo("ya_activo");
        assertThat(estado(baja(gestorA, id, "2012-01-01", "VOLUNTARIA"))).isEqualTo(200);
        assertThat(error(baja(gestorA, id, "2012-02-01", "VOLUNTARIA"))).isEqualTo("ya_de_baja");
    }

    @Test
    void trasUnFallecimientoNoHayReingreso() throws Exception {
        String id = crear(gestorA, "Difunto", 1, "2010-01-01");
        baja(gestorA, id, "2020-01-01", "FALLECIMIENTO");

        MvcResult reingreso = reingreso(gestorA, id, "2021-01-01");

        assertThat(estado(reingreso)).isEqualTo(409);
        assertThat(error(reingreso)).isEqualTo("reingreso_no_permitido");
    }

    @Test
    void validaLasFechasDeBajaYDeReingreso() throws Exception {
        String id = crear(gestorA, "Fechas", 1, "2010-01-01");
        String manana = LocalDate.now(ZoneId.of("Europe/Madrid")).plusDays(1).toString();

        assertThat(campoConError(baja(gestorA, id, "2009-12-31", "OTRO"))).isEqualTo("fecha");
        assertThat(campoConError(baja(gestorA, id, manana, "OTRO"))).isEqualTo("fecha");
        assertThat(campoConError(gestorA.hacerConCsrf(json(post(HERMANOS + "/" + id + "/baja"), "{\"fecha\": \"2015-01-01\"}"))))
                .isEqualTo("motivo");
        baja(gestorA, id, "2015-01-01", "OTRO");
        assertThat(campoConError(reingreso(gestorA, id, "2015-01-01"))).isEqualTo("fecha");
        assertThat(campoConError(reingreso(gestorA, id, manana))).isEqualTo("fecha");
    }

    @Test
    void sinFechaLaBajaYElReingresoSonDeHoy() throws Exception {
        String id = crear(gestorA, "Hoy", 1, "2010-01-01");
        String hoy = LocalDate.now(ZoneId.of("Europe/Madrid")).toString();

        String ficha = cuerpo(gestorA.hacerConCsrf(json(post(HERMANOS + "/" + id + "/baja"), "{\"motivo\": \"OTRO\"}")));

        assertThat((String) JsonPath.read(ficha, "$.fechaBaja")).isEqualTo(hoy);
    }

    // --- Acceso de quien causa baja (D-S16-1) ----------------------------------------------------

    @Test
    void laBajaRetiraElAccesoVinculadoYAnulaLasInvitaciones() throws Exception {
        Persona persona = Persona.nueva("Con acceso", "hermano");
        UUID usuario = datos.usuarioEn(persona, entidadA);
        datos.perfil(usuario, entidadA, "HERMANO");
        UUID membresia = jdbc.queryForObject("SELECT id FROM membresia WHERE usuario_id = ? AND entidad_id = ?",
                UUID.class, usuario, entidadA);
        String conAcceso = crear(gestorA, "Con acceso", 1, "2010-01-01");
        assertThat(estado(gestorA.hacerConCsrf(json(put(HERMANOS + "/" + conAcceso + "/acceso"),
                "{\"membresiaId\": \"" + membresia + "\"}")))).isEqualTo(200);
        String invitado = id(gestorA.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "Invitado", "apellido1": "Prueba", "numero": 2, "fechaAlta": "2010-01-01",
                 "email": "invitado.s16@ejemplo.test"}""")));
        assertThat(estado(gestorA.hacerConCsrf(post(HERMANOS + "/" + invitado + "/acceso")))).isEqualTo(201);

        String ficha = cuerpo(baja(gestorA, conAcceso, "2020-01-01", "VOLUNTARIA"));
        baja(gestorA, invitado, "2020-01-01", "VOLUNTARIA");

        assertThat((String) JsonPath.read(ficha, "$.acceso.estado")).isEqualTo("SIN_ACCESO");
        assertThat(jdbc.queryForObject("SELECT estado FROM membresia WHERE id = ?", String.class, membresia))
                .isEqualTo("BAJA");
        assertThat(jdbc.queryForObject("SELECT estado FROM acceso_pendiente WHERE hermano_id = ?", String.class,
                UUID.fromString(invitado))).isEqualTo("ANULADO");
        reingreso(gestorA, conAcceso, "2021-01-01");
        assertThat(jdbc.queryForObject("SELECT estado FROM membresia WHERE id = ?", String.class, membresia))
                .as("el reingreso no devuelve el acceso").isEqualTo("BAJA");
    }

    @Test
    void nadieSeDaDeBajaASiMismoConSuAcceso() throws Exception {
        UUID membresia = jdbc.queryForObject("""
                SELECT m.id FROM membresia m JOIN membresia_perfil mp ON mp.membresia_id = m.id
                 JOIN perfil p ON p.id = mp.perfil_id
                 WHERE m.entidad_id = ? AND p.nombre LIKE 'P\\_%' LIMIT 1""", UUID.class, entidadA);
        String propia = crear(gestorA, "Yo mismo", 1, "2010-01-01");
        gestorA.hacerConCsrf(json(put(HERMANOS + "/" + propia + "/acceso"), "{\"membresiaId\": \"" + membresia + "\"}"));

        MvcResult baja = baja(gestorA, propia, "2020-01-01", "VOLUNTARIA");

        assertThat(error(baja)).isEqualTo("accion_sobre_si_mismo");
        assertThat((String) JsonPath.read(cuerpo(gestorA.hacer(get(HERMANOS + "/" + propia))), "$.estado"))
                .as("la baja se deshace entera").isEqualTo("ACTIVO");
    }

    // --- Corrección del historial ----------------------------------------------------------------

    @Test
    void seAnadenCorrigenYBorranPeriodosAntiguosSinSolapes() throws Exception {
        String id = crear(gestorA, "Papel", 1, "2010-01-01");

        MvcResult anadido = gestorA.hacerConCsrf(json(post(HERMANOS + "/" + id + "/periodos"), """
                {"fechaAlta": "1990-01-01", "fechaBaja": "1995-01-01", "motivoBaja": "IMPAGO"}"""));
        assertThat(estado(anadido)).isEqualTo(200);
        String antiguo = JsonPath.read(cuerpo(anadido), "$.periodos[0].id");
        String actual = JsonPath.read(cuerpo(anadido), "$.periodos[1].id");

        assertThat(campoConError(gestorA.hacerConCsrf(json(post(HERMANOS + "/" + id + "/periodos"), """
                {"fechaAlta": "1994-01-01", "fechaBaja": "1996-01-01", "motivoBaja": "OTRO"}""")))).isEqualTo("fechaAlta");
        assertThat(campoConError(gestorA.hacerConCsrf(json(post(HERMANOS + "/" + id + "/periodos"), """
                {"fechaAlta": "1980-01-01"}""")))).isEqualTo("fechaBaja");
        assertThat(campoConError(gestorA.hacerConCsrf(json(put(HERMANOS + "/" + id + "/periodos/" + actual), """
                {"fechaAlta": "2010-01-01", "fechaBaja": "2011-01-01", "motivoBaja": "OTRO"}""")))).isEqualTo("fechaBaja");

        MvcResult corregido = gestorA.hacerConCsrf(json(put(HERMANOS + "/" + id + "/periodos/" + antiguo), """
                {"fechaAlta": "1991-01-01", "fechaBaja": "1995-06-01", "motivoBaja": "VOLUNTARIA"}"""));
        assertThat(estado(corregido)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(corregido), "$.periodos[0].motivoBaja")).isEqualTo("VOLUNTARIA");

        assertThat(campoConError(gestorA.hacerConCsrf(delete(HERMANOS + "/" + id + "/periodos/" + actual))))
                .isEqualTo("periodo");
        MvcResult borrado = gestorA.hacerConCsrf(delete(HERMANOS + "/" + id + "/periodos/" + antiguo));
        assertThat(estado(borrado)).isEqualTo(200);
        assertThat((List<?>) JsonPath.read(cuerpo(borrado), "$.periodos")).hasSize(1);
    }

    @Test
    void cambiarLaFechaDeAltaEnLaFichaCambiaLaDelPeriodoActual() throws Exception {
        String id = crear(gestorA, "Alta movida", 1, "2010-01-01");

        MvcResult cambio = gestorA.hacerConCsrf(json(put(HERMANOS + "/" + id), """
                {"nombre": "Alta movida", "apellido1": "Prueba", "numero": 1, "fechaAlta": "2008-05-05"}"""));

        assertThat(estado(cambio)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(cambio), "$.periodos[0].fechaAlta")).isEqualTo("2008-05-05");
        assertThat((String) JsonPath.read(cuerpo(cambio), "$.antiguedad.desde")).isEqualTo("2008-05-05");
    }

    // --- Listado ---------------------------------------------------------------------------------

    @Test
    void elCensoSeFiltraPorEstadoYSeOrdenaPorAntiguedad() throws Exception {
        crear(gestorA, "Nuevo", 1, "2020-01-01");
        crear(gestorA, "Antiguo", 2, "1990-01-01");
        String deBaja = crear(gestorA, "Ido", 3, "1980-01-01");
        crear(gestorA, "Medio", 4, "2005-01-01");
        baja(gestorA, deBaja, "2000-01-01", "VOLUNTARIA");

        assertThat(nombresPorAntiguedad()).containsExactly("Antiguo", "Medio", "Nuevo");
        assertThat(nombres(cuerpo(gestorA.hacer(get(HERMANOS).param("estado", "BAJA"))))).containsExactly("Ido");
        assertThat(nombres(cuerpo(gestorA.hacer(get(HERMANOS).param("estado", "TODOS").param("orden", "ANTIGUEDAD")))))
                .containsExactly("Antiguo", "Medio", "Nuevo", "Ido");
        String listado = cuerpo(gestorA.hacer(get(HERMANOS).param("estado", "ACTIVO").param("buscar", "antiguo")));
        assertThat((Integer) JsonPath.read(listado, "$.elementos[0].antiguedad.anios")).isGreaterThanOrEqualTo(36);
        assertThat(nombres(cuerpo(gestorA.hacer(get(HERMANOS).param("estado", "ACTIVO").param("buscar", "ido")))))
                .isEmpty();
    }

    // --- Renumeración ----------------------------------------------------------------------------

    @Test
    void laRenumeracionSePrevisualizaSeConfirmaYEsIdempotente() throws Exception {
        crear(gestorA, "Nuevo", 1, "2020-01-01");
        crear(gestorA, "Antiguo", 7, "1990-01-01");
        String deBaja = crear(gestorA, "Ido", 3, "1980-01-01");
        crear(gestorA, "Medio", 9, "2005-01-01");
        baja(gestorA, deBaja, "2000-01-01", "VOLUNTARIA");
        crear(gestorB, "De B", 7, "1990-01-01");

        String previa = cuerpo(gestorA.hacer(get(RENUMERACION)));
        String huella = JsonPath.read(previa, "$.huella");
        assertThat((Integer) JsonPath.read(previa, "$.total")).isEqualTo(4);

        MvcResult aplicada = renumerar(gestorA, huella);

        assertThat(estado(aplicada)).isEqualTo(200);
        assertThat((List<?>) JsonPath.read(cuerpo(aplicada), "$.cambios")).isEmpty();
        assertThat(numeros()).containsExactly("Antiguo:1", "Medio:2", "Nuevo:3", "Ido:4");
        assertThat(estado(renumerar(gestorA, huella))).as("otra vez, sin cambios").isEqualTo(200);
        assertThat(numeros()).containsExactly("Antiguo:1", "Medio:2", "Nuevo:3", "Ido:4");
        assertThat(jdbc.queryForObject("SELECT numero FROM hermano WHERE entidad_id = ?", Integer.class, entidadB))
                .as("no toca otra entidad").isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE accion = 'censo.renumerar' AND entidad_id = ?",
                Long.class, entidadA)).isEqualTo(1);

        crear(gestorA, "Recien", null, "2026-01-01");
        MvcResult desactualizada = renumerar(gestorA, huella);
        assertThat(estado(desactualizada)).isEqualTo(409);
        assertThat(error(desactualizada)).isEqualTo("renumeracion_desactualizada");
    }

    // --- Permisos y acceso cruzado ---------------------------------------------------------------

    @Test
    void conCensoVerSeConsultaElHistorialPeroNoSeCambiaNada() throws Exception {
        String id = crear(gestorA, "Solo ver", 1, "2010-01-01");
        String periodo = JsonPath.read(cuerpo(gestorA.hacer(get(HERMANOS + "/" + id))), "$.periodos[0].id");
        Navegador consultor = personaCon(entidadA, "CENSO:VER", "CONFIGURACION:VER");

        assertThat(estado(consultor.hacer(get(HERMANOS + "/" + id + "/periodos")))).isEqualTo(200);
        assertThat(estado(baja(consultor, id, "2020-01-01", "OTRO"))).isEqualTo(403);
        assertThat(estado(reingreso(consultor, id, "2020-01-01"))).isEqualTo(403);
        assertThat(estado(consultor.hacerConCsrf(json(post(HERMANOS + "/" + id + "/periodos"), """
                {"fechaAlta": "1990-01-01", "fechaBaja": "1995-01-01", "motivoBaja": "IMPAGO"}""")))).isEqualTo(403);
        assertThat(estado(consultor.hacerConCsrf(delete(HERMANOS + "/" + id + "/periodos/" + periodo)))).isEqualTo(403);
        assertThat(estado(consultor.hacer(get(RENUMERACION)))).isEqualTo(403);
        assertThat(estado(consultor.hacerConCsrf(json(put(REGLA), "{\"regla\": \"SUMA_PERIODOS\"}")))).isEqualTo(403);
    }

    @Test
    void desdeBNoSeVeNiSeTocaElHistorialDeUnHermanoDeA() throws Exception {
        String id = crear(gestorA, "De A", 1, "2010-01-01");
        String periodo = JsonPath.read(cuerpo(gestorA.hacer(get(HERMANOS + "/" + id))), "$.periodos[0].id");
        String ruta = HERMANOS + "/" + id;
        String nuevoPeriodo = """
                {"fechaAlta": "1990-01-01", "fechaBaja": "1995-01-01", "motivoBaja": "IMPAGO"}""";

        for (MvcResult r : List.of(
                gestorB.hacer(get(ruta + "/periodos")),
                baja(gestorB, id, "2020-01-01", "OTRO"),
                reingreso(gestorB, id, "2020-01-01"),
                gestorB.hacerConCsrf(json(post(ruta + "/periodos"), nuevoPeriodo)),
                gestorB.hacerConCsrf(json(put(ruta + "/periodos/" + periodo), nuevoPeriodo)),
                gestorB.hacerConCsrf(delete(ruta + "/periodos/" + periodo)))) {
            assertThat(estado(r)).as(r.getRequest().getMethod() + " " + r.getRequest().getRequestURI()).isEqualTo(404);
        }
        // Un periodo de A tampoco se alcanza desde una ficha de B.
        String deB = crear(gestorB, "De B", 1, "2010-01-01");
        assertThat(estado(gestorB.hacerConCsrf(delete(HERMANOS + "/" + deB + "/periodos/" + periodo)))).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM hermano_periodo WHERE hermano_id = ?", Long.class,
                UUID.fromString(id))).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT estado FROM hermano WHERE id = ?", String.class, UUID.fromString(id)))
                .isEqualTo("ACTIVO");
    }

    @Test
    void laBaseImpidePeriodosDeOtraEntidadYDosPeriodosAbiertos() throws Exception {
        String id = crear(gestorA, "Base", 1, "2010-01-01");

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO hermano_periodo (id, entidad_id, hermano_id, fecha_alta) VALUES (?, ?, ?, '2011-01-01')""",
                UUID.randomUUID(), entidadB, UUID.fromString(id))).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO hermano_periodo (id, entidad_id, hermano_id, fecha_alta) VALUES (?, ?, ?, '2011-01-01')""",
                UUID.randomUUID(), entidadA, UUID.fromString(id))).isInstanceOf(DataIntegrityViolationException.class);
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

    private String crear(Navegador navegador, String nombre, Integer numero, String alta) throws Exception {
        return id(navegador.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba", "numero": %s, "fechaAlta": "%s"}"""
                .formatted(nombre, numero, alta))));
    }

    private MvcResult baja(Navegador navegador, String id, String fecha, String motivo) throws Exception {
        return navegador.hacerConCsrf(json(post(HERMANOS + "/" + id + "/baja"),
                "{\"fecha\": \"" + fecha + "\", \"motivo\": \"" + motivo + "\"}"));
    }

    private MvcResult reingreso(Navegador navegador, String id, String fecha) throws Exception {
        return navegador.hacerConCsrf(json(post(HERMANOS + "/" + id + "/reingreso"), "{\"fecha\": \"" + fecha + "\"}"));
    }

    private MvcResult renumerar(Navegador navegador, String huella) throws Exception {
        return navegador.hacerConCsrf(json(post(RENUMERACION), "{\"huella\": \"" + huella + "\"}"));
    }

    private List<String> nombresPorAntiguedad() throws Exception {
        return nombres(cuerpo(gestorA.hacer(get(HERMANOS).param("estado", "ACTIVO").param("orden", "ANTIGUEDAD"))));
    }

    private List<String> numeros() {
        return jdbc.queryForList("SELECT nombre || ':' || numero FROM hermano WHERE entidad_id = ? ORDER BY numero",
                String.class, entidadA);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder peticion, String cuerpo) {
        return peticion.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }

    private static List<String> nombres(String listado) {
        return JsonPath.read(listado, "$.elementos[*].nombre");
    }

    private static String id(MvcResult resultado) throws Exception {
        assertThat(resultado.getResponse().getStatus()).as(resultado.getResponse().getContentAsString()).isEqualTo(201);
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.id");
    }

    private static int estado(MvcResult resultado) {
        return resultado.getResponse().getStatus();
    }

    private static String cuerpo(MvcResult resultado) throws Exception {
        return resultado.getResponse().getContentAsString();
    }

    private static String error(MvcResult resultado) throws Exception {
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.error");
    }

    private static String campoConError(MvcResult resultado) throws Exception {
        assertThat(resultado.getResponse().getStatus()).as(resultado.getResponse().getContentAsString()).isEqualTo(422);
        List<String> campos = JsonPath.read(resultado.getResponse().getContentAsString(), "$.campos[*].campo");
        return campos.getFirst();
    }
}
