package es.mananta.tesoreria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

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

/** Cuota de ingreso y plazos largos (S50). */
class CuotaIngresoIT extends PruebaAccesoCruzado {

    private static final String CONFIG = "/api/tesoreria/cuotas/ingreso";
    private static final String INGRESO = "/api/tesoreria/cuota-ingreso";
    private static final String EXTRAS = "/api/tesoreria/extraordinarias";
    private static final String HERMANOS = "/api/censo/hermanos";
    private static final LocalDate HOY = LocalDate.now(ZoneId.of("Europe/Madrid"));

    private Navegador tesoreroA;
    private Navegador tesoreroB;

    @BeforeEach
    void tesoreros() throws Exception {
        AUTH.olvidarFallos();
        tesoreroA = personaCon(entidadA, "TESORERIA:EDITAR", "CENSO:EDITAR");
        tesoreroB = personaCon(entidadB, "TESORERIA:EDITAR", "CENSO:EDITAR");
    }

    // --- Configuración -----------------------------------------------------------------------------

    @Test
    void alPrincipioEstaApagadaConDoceMesesYSeConfigura() throws Exception {
        String antes = cuerpo(tesoreroA.hacer(get("/api/tesoreria/cuotas")));
        assertThat((Boolean) JsonPath.read(antes, "$.ingreso.activa")).isFalse();
        assertThat((Integer) JsonPath.read(antes, "$.ingreso.duracionMaxima")).isEqualTo(12);

        MvcResult r = configurar(tesoreroA, true, "300.00", "MENSUAL", 24, 36);
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(r), "$.ingreso.plazos")).isEqualTo(24);
        assertThat((String) JsonPath.read(cuerpo(r), "$.ingreso.concepto")).isEqualTo("Derecho de propiedad");
        // La configuración ordinaria no la borra, y la otra entidad sigue con la suya.
        assertThat(estado(tesoreroA.hacerConCsrf(json(put("/api/tesoreria/cuotas"),
                "{\"fraccionamiento\": \"MENSUAL\", \"prorrateoAltas\": false}")))).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroA.hacer(get("/api/tesoreria/cuotas"))),
                "$.ingreso.duracionMaxima")).isEqualTo(36);
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroB.hacer(get("/api/tesoreria/cuotas"))),
                "$.ingreso.duracionMaxima")).isEqualTo(12);
    }

    @Test
    void laConfiguracionRechazaLoQueNoCabe() throws Exception {
        assertThat(estado(configurar(tesoreroA, true, "null", "MENSUAL", 1, 12))).as("activa sin importe").isEqualTo(422);
        assertThat(estado(configurar(tesoreroA, true, "100", "MENSUAL", 13, 12))).isEqualTo(422);
        assertThat(estado(configurar(tesoreroA, true, "100", "ANUAL", 2, 12))).isEqualTo(422);
        assertThat(estado(configurar(tesoreroA, true, "100", "ANUAL", 1, 61))).isEqualTo(422);
        assertThat(estado(configurar(tesoreroA, true, "100", "ANUAL", 1, 11))).isEqualTo(422);
        assertThat(estado(configurar(tesoreroA, true, "0.05", "MENSUAL", 12, 12))).isEqualTo(422);
        assertThat(estado(configurar(tesoreroA, true, "100", "ANUAL", 5, 60))).isEqualTo(200);
        assertThat(estado(configurar(tesoreroA, false, "null", "MENSUAL", 1, 12))).isEqualTo(200);
    }

    // --- Cobrar --------------------------------------------------------------------------------------

    @Test
    void cobrarEnSesentaMesesCreaLosRecibosDeTodosLosEjercicios() throws Exception {
        configurar(tesoreroA, true, "1000.00", "MENSUAL", 60, 60);
        String h = alta(tesoreroA, "Nuevo", HOY);
        LocalDate primero = HOY.plusDays(3);
        MvcResult r = cobrar(tesoreroA, h, "1000.00", "MENSUAL", 60, primero, null, 0);
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        assertThat((Integer) JsonPath.read(cuerpo(r), "$.recibos")).isEqualTo(60);

        UUID id = UUID.fromString(h);
        assertThat(jdbc.queryForObject("SELECT sum(importe) FROM recibo WHERE hermano_id = ?", BigDecimal.class, id))
                .isEqualByComparingTo("1000.00");
        assertThat(jdbc.queryForObject("SELECT max(fecha_inicio) FROM recibo WHERE hermano_id = ?", LocalDate.class, id))
                .isEqualTo(primero.plusMonths(59));
        // Cada recibo se numera en el ejercicio (año natural) de su fecha.
        assertThat(jdbc.queryForObject("SELECT bool_and(ejercicio = extract(year FROM fecha_inicio)) FROM recibo "
                + "WHERE hermano_id = ?", Boolean.class, id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT concepto FROM recibo WHERE hermano_id = ? AND plazo = 60", String.class,
                id)).isEqualTo("Derecho de propiedad, plazo 60 de 60");
    }

    @Test
    void laFrecuenciaSeparaLosPlazos() throws Exception {
        configurar(tesoreroA, true, "100.00", "ANUAL", 3, 36);
        String h = alta(tesoreroA, "Anual", HOY);
        assertThat(estado(cobrar(tesoreroA, h, "100.00", "ANUAL", 3, HOY, null, 0))).isEqualTo(201);
        assertThat(fechas(h)).containsExactly(HOY, HOY.plusMonths(12), HOY.plusMonths(24));
        String t = alta(tesoreroA, "Trimestral", HOY);
        assertThat(estado(cobrar(tesoreroA, t, "100.00", "TRIMESTRAL", 2, HOY, null, 0))).isEqualTo(201);
        assertThat(fechas(t)).containsExactly(HOY, HOY.plusMonths(3));
        String s = alta(tesoreroA, "Semestral", HOY);
        assertThat(estado(cobrar(tesoreroA, s, "100.00", "SEMESTRAL", 6, HOY, null, 0))).isEqualTo(201);
        assertThat(fechas(s)).last().isEqualTo(HOY.plusMonths(30));
    }

    @Test
    void noSeCobraMasAllaDeLaDuracionMaximaNiConPrimerCobroLejano() throws Exception {
        String h = alta(tesoreroA, "Limite", HOY);
        assertThat(estado(cobrar(tesoreroA, h, "100.00", "MENSUAL", 13, HOY, null, 0))).isEqualTo(422);
        assertThat(estado(cobrar(tesoreroA, h, "100.00", "SEMESTRAL", 3, HOY, null, 0))).isEqualTo(422);
        assertThat(estado(cobrar(tesoreroA, h, "0.00", "MENSUAL", 1, HOY, null, 0))).isEqualTo(422);
        MvcResult lejos = cobrar(tesoreroA, h, "100.00", "MENSUAL", 1, HOY.plusYears(3), null, 0);
        assertThat(error(lejos)).isEqualTo("periodo_no_valido");
        assertThat(recibosDe(h)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cuota_extraordinaria WHERE entidad_id = ?", Long.class,
                entidadA)).as("no queda una cuota a medias").isZero();
        assertThat(estado(cobrar(tesoreroA, h, "100.00", "MENSUAL", 12, HOY, null, 0))).isEqualTo(201);
    }

    @Test
    void noSeCobraDosVecesSalvoAMano() throws Exception {
        String h = alta(tesoreroA, "Repite", HOY);
        assertThat(estado(cobrar(tesoreroA, h, "50.00", "MENSUAL", 1, HOY, null, 0))).isEqualTo(201);
        MvcResult otra = cobrar(tesoreroA, h, "50.00", "MENSUAL", 1, HOY, null, 0);
        assertThat(estado(otra)).isEqualTo(409);
        assertThat(error(otra)).isEqualTo("ingreso_ya_cobrado");
        assertThat(recibosDe(h)).isEqualTo(1);

        // Reingreso: sigue constando la primera; solo se cobra otra diciendo que ya se ha visto.
        assertThat(estado(tesoreroA.hacerConCsrf(json(post(HERMANOS + "/" + h + "/baja"),
                "{\"motivo\": \"VOLUNTARIA\"}")))).isEqualTo(200);
        MvcResult deBaja = cobrar(tesoreroA, h, "50.00", "MENSUAL", 1, HOY, null, 1);
        assertThat(error(deBaja)).isEqualTo("ya_de_baja");
        assertThat(jdbc.queryForObject("SELECT estado FROM recibo WHERE hermano_id = ?", String.class,
                UUID.fromString(h))).as("la baja no anula los plazos").isEqualTo("PENDIENTE");
        jdbc.update("UPDATE hermano SET estado = 'ACTIVO', fecha_baja = NULL WHERE id = ?", UUID.fromString(h));
        assertThat((List<?>) JsonPath.read(cuerpo(tesoreroA.hacer(get(INGRESO + "/hermanos/" + h))), "$.cobradas"))
                .hasSize(1);
        assertThat(estado(cobrar(tesoreroA, h, "50.00", "MENSUAL", 1, HOY, null, 1))).isEqualTo(201);
        assertThat(recibosDe(h)).isEqualTo(2);
    }

    @Test
    void dosCobrosALaVezSoloCreanUno() throws Exception {
        String h = alta(tesoreroA, "Doble", HOY);
        ExecutorService hilos = Executors.newFixedThreadPool(3);
        try {
            Callable<MvcResult> tarea = () -> cobrar(tesoreroA, h, "50.00", "MENSUAL", 2, HOY, null, 0);
            List<Integer> estados = new java.util.ArrayList<>();
            for (Future<MvcResult> f : hilos.invokeAll(List.of(tarea, tarea, tarea))) {
                estados.add(estado(f.get()));
            }
            assertThat(estados).containsExactlyInAnyOrder(201, 409, 409);
        } finally {
            hilos.shutdown();
        }
        assertThat(recibosDe(h)).isEqualTo(2);
    }

    @Test
    void laFormaDePagoSeEligeYSinElegirDependeDelMandato() throws Exception {
        String h = alta(tesoreroA, "Banco", HOY);
        cobrar(tesoreroA, h, "50.00", "MENSUAL", 1, HOY, "DOMICILIACION", 0);
        assertThat(formaDe(h)).isEqualTo("DOMICILIACION");
        String v = alta(tesoreroA, "Ventanilla", HOY);
        cobrar(tesoreroA, v, "50.00", "MENSUAL", 1, HOY, null, 0);
        assertThat(formaDe(v)).isEqualTo("VENTANILLA");

        // La elegida se conserva al retirar la emisión y volver a emitir.
        String cuota = cuotaDe(h);
        assertThat(estado(tesoreroA.hacerConCsrf(delete(EXTRAS + "/" + cuota + "/emision")))).isEqualTo(204);
        assertThat(estado(tesoreroA.hacerConCsrf(post(EXTRAS + "/" + cuota + "/emision")))).isEqualTo(200);
        assertThat(formaDe(h)).isEqualTo("DOMICILIACION");
    }

    // --- Consulta -------------------------------------------------------------------------------------

    @Test
    void seProponeLaFechaDeAltaOLaDeHoySiEsAntigua() throws Exception {
        String nuevo = alta(tesoreroA, "Nuevo", HOY.minusDays(2));
        String antiguo = alta(tesoreroA, "Antiguo", LocalDate.of(2001, 2, 3));
        assertThat((String) JsonPath.read(cuerpo(tesoreroA.hacer(get(INGRESO + "/hermanos/" + nuevo))),
                "$.fechaPropuesta")).isEqualTo(HOY.minusDays(2).toString());
        assertThat((String) JsonPath.read(cuerpo(tesoreroA.hacer(get(INGRESO + "/hermanos/" + antiguo))),
                "$.fechaPropuesta")).isEqualTo(HOY.toString());
    }

    @Test
    void lasAltasRecientesSinCuotaSoloSalenSiEstaActiva() throws Exception {
        String nuevo = alta(tesoreroA, "Nuevo", HOY.minusDays(5));
        alta(tesoreroA, "Antiguo", HOY.minusDays(200));
        String cobrado = alta(tesoreroA, "Cobrado", HOY);
        cobrar(tesoreroA, cobrado, "50.00", "MENSUAL", 1, HOY, null, 0);
        assertThat((List<?>) JsonPath.read(cuerpo(tesoreroA.hacer(get(INGRESO + "/altas-sin-cuota"))), "$")).isEmpty();
        configurar(tesoreroA, true, "50.00", "MENSUAL", 1, 12);
        assertThat((List<String>) JsonPath.read(cuerpo(tesoreroA.hacer(get(INGRESO + "/altas-sin-cuota"))), "$[*].id"))
                .containsExactly(nuevo);
    }

    @Test
    void enExtraordinariasVanApartadasConSuHermanoYNoCambianDeHermano() throws Exception {
        String h = alta(tesoreroA, "Lola", HOY);
        String otro = alta(tesoreroA, "Otro", HOY);
        cobrar(tesoreroA, h, "50.00", "MENSUAL", 1, HOY, null, 0);
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroA.hacer(get(EXTRAS))), "$.total")).isZero();
        String lista = cuerpo(tesoreroA.hacer(get(EXTRAS + "?ingreso=true")));
        assertThat((String) JsonPath.read(lista, "$.elementos[0].hermano")).isEqualTo("Lola Prueba");
        String cuota = cuotaDe(h);
        assertThat(estado(tesoreroA.hacerConCsrf(json(post(EXTRAS + "/" + cuota + "/hermanos"),
                "{\"hermanos\": [\"" + otro + "\"]}")))).isEqualTo(409);
        assertThat(estado(tesoreroA.hacerConCsrf(delete(EXTRAS + "/" + cuota + "/hermanos/" + h)))).isEqualTo(409);

        assertThat(estado(tesoreroA.hacerConCsrf(delete(EXTRAS + "/" + cuota + "/emision")))).isEqualTo(204);
        long version = ((Number) JsonPath.read(cuerpo(tesoreroA.hacer(get(EXTRAS + "/" + cuota))), "$.version")).longValue();
        assertThat(estado(editar(cuota, otro, version))).as("otro hermano").isEqualTo(422);
        assertThat(estado(editar(cuota, h, version))).isEqualTo(200);
        assertThat(estado(tesoreroA.hacerConCsrf(delete(EXTRAS + "/" + cuota)))).isEqualTo(204);
    }

    // --- Plazos largos en las demás extraordinarias -----------------------------------------------------

    @Test
    void unaExtraordinariaPuedeDurarMasDeUnAnoSiLaEntidadLoPermite() throws Exception {
        alta(tesoreroA, "Uno", HOY);
        assertThat(estado(crearExtra(18, "MENSUAL"))).isEqualTo(422);
        configurar(tesoreroA, false, "null", "MENSUAL", 1, 48);
        MvcResult r = crearExtra(8, "SEMESTRAL");
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        String cuota = JsonPath.read(cuerpo(r), "$.cuota.id");
        // Con el máximo rebajado, el borrador preparado antes ya no se emite.
        configurar(tesoreroA, false, "null", "MENSUAL", 1, 24);
        assertThat(estado(tesoreroA.hacerConCsrf(post(EXTRAS + "/" + cuota + "/emision")))).isEqualTo(422);
        configurar(tesoreroA, false, "null", "MENSUAL", 1, 48);
        assertThat(estado(tesoreroA.hacerConCsrf(post(EXTRAS + "/" + cuota + "/emision")))).isEqualTo(200);
        // Emitida, volver a emitir no duplica aunque el máximo baje después.
        configurar(tesoreroA, false, "null", "MENSUAL", 1, 12);
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroA.hacerConCsrf(post(EXTRAS + "/" + cuota + "/emision"))),
                "$.yaExistian")).isEqualTo(8);
    }

    // --- Portal -------------------------------------------------------------------------------------------

    @Test
    void elPortalAbreElAnoEnCursoYSeparaLosPlazosFuturos() throws Exception {
        configurar(tesoreroA, true, "300.00", "ANUAL", 3, 36);
        String h = alta(tesoreroA, "Portal", HOY);
        cobrar(tesoreroA, h, "300.00", "ANUAL", 3, HOY, null, 0);
        Persona persona = Persona.nueva("Hermano del portal", "hermano");
        UUID usuario = datos.usuarioEn(persona, entidadA);
        datos.perfil(usuario, entidadA, "HERMANO");
        jdbc.update("UPDATE membresia SET hermano_id = ? WHERE usuario_id = ? AND entidad_id = ?", UUID.fromString(h),
                usuario, entidadA);
        String pagina = cuerpo(entrar(persona, entidadA).hacer(get("/api/portal/recibos")));
        assertThat((Integer) JsonPath.read(pagina, "$.ejercicio")).isEqualTo(HOY.getYear());
        assertThat((Integer) JsonPath.read(pagina, "$.resumen.pendientes")).isEqualTo(3);
        assertThat((Integer) JsonPath.read(pagina, "$.resumen.futuros")).isEqualTo(2);
        assertThat(new BigDecimal(JsonPath.read(pagina, "$.resumen.importeFuturo").toString()))
                .isEqualByComparingTo("200.00");
    }

    // --- Autorización y acceso cruzado ----------------------------------------------------------------------

    @Test
    void conSoloVerSeConsultaPeroNoSeCobraNiSeConfigura() throws Exception {
        String h = alta(tesoreroA, "Uno", HOY);
        Navegador lector = personaCon(entidadA, "TESORERIA:VER");
        Navegador secretaria = personaCon(entidadA, "CENSO:EDITAR");
        assertThat(estado(lector.hacer(get(INGRESO + "/hermanos/" + h)))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(INGRESO + "/altas-sin-cuota")))).isEqualTo(200);
        assertThat(estado(configurar(lector, true, "50.00", "MENSUAL", 1, 12))).isEqualTo(403);
        assertThat(estado(cobrar(lector, h, "50.00", "MENSUAL", 1, HOY, null, 0))).isEqualTo(403);
        assertThat(estado(cobrar(secretaria, h, "50.00", "MENSUAL", 1, HOY, null, 0))).isEqualTo(403);
        assertThat(estado(secretaria.hacer(get(INGRESO + "/hermanos/" + h)))).isEqualTo(403);
        assertThat(recibosDe(h)).isZero();
    }

    @Test
    void laOtraEntidadNoVeNiCobraAHermanosAjenos() throws Exception {
        configurar(tesoreroA, true, "50.00", "MENSUAL", 1, 12);
        configurar(tesoreroB, true, "50.00", "MENSUAL", 1, 12);
        String deA = alta(tesoreroA, "DeA", HOY);
        assertThat(estado(tesoreroB.hacer(get(INGRESO + "/hermanos/" + deA)))).isEqualTo(404);
        assertThat(estado(cobrar(tesoreroB, deA, "50.00", "MENSUAL", 1, HOY, null, 0))).isEqualTo(404);
        assertThat((List<?>) JsonPath.read(cuerpo(tesoreroB.hacer(get(INGRESO + "/altas-sin-cuota"))), "$")).isEmpty();
        cobrar(tesoreroA, deA, "50.00", "MENSUAL", 1, HOY, null, 0);
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroB.hacer(get(EXTRAS + "?ingreso=true"))), "$.total")).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recibo WHERE entidad_id = ?", Long.class, entidadB)).isZero();
    }

    // --- Migración --------------------------------------------------------------------------------------------

    @Test
    void laBaseDeDatosRechazaDuracionesYCuotasIncoherentes() {
        UUID usuario = jdbc.queryForObject("SELECT id FROM usuario LIMIT 1", UUID.class);
        assertThatThrownBy(() -> insertarCuota(6, "ANUAL", false, "TODOS", usuario))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertarCuota(1, "MENSUAL", true, "TODOS", usuario))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertarCuota(0, "MENSUAL", false, "TODOS", usuario))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(insertarCuota(5, "ANUAL", false, "TODOS", usuario)).isEqualTo(1);
    }

    // --- Utilidades ---------------------------------------------------------------------------------------------

    private int insertarCuota(int plazos, String frecuencia, boolean ingreso, String alcance, UUID usuario) {
        return jdbc.update("""
                INSERT INTO cuota_extraordinaria (id, entidad_id, concepto, importe, fecha_cargo, plazos, frecuencia,
                    ingreso, alcance, creado_por) VALUES (?, ?, 'x', 10, ?, ?, ?, ?, ?, ?)""", UUID.randomUUID(),
                entidadA, HOY, plazos, frecuencia, ingreso, alcance, usuario);
    }

    private MvcResult configurar(Navegador n, boolean activa, String importe, String frecuencia, int plazos,
            int duracion) throws Exception {
        return n.hacerConCsrf(json(put(CONFIG), """
                {"activa": %s, "concepto": " Derecho de propiedad ", "importe": %s, "frecuencia": "%s", "plazos": %d,
                 "duracionMaxima": %d}""".formatted(activa, importe, frecuencia, plazos, duracion)));
    }

    private MvcResult cobrar(Navegador n, String hermano, String importe, String frecuencia, int plazos,
            LocalDate primero, String forma, int previas) throws Exception {
        return n.hacerConCsrf(json(post(INGRESO + "/hermanos/" + hermano), """
                {"concepto": "Derecho de propiedad", "importe": %s, "frecuencia": "%s", "plazos": %d,
                 "primerCobro": "%s", "formaPago": %s, "previas": %d}""".formatted(importe, frecuencia, plazos, primero,
                forma == null ? "null" : "\"" + forma + "\"", previas)));
    }

    private MvcResult crearExtra(int plazos, String frecuencia) throws Exception {
        return tesoreroA.hacerConCsrf(json(post(EXTRAS), """
                {"concepto": "Obras", "importe": 80, "fechaCargo": "%s", "plazos": %d, "frecuencia": "%s",
                 "alcance": "TODOS"}""".formatted(HOY, plazos, frecuencia)));
    }

    private MvcResult editar(String cuota, String hermano, long version) throws Exception {
        return tesoreroA.hacerConCsrf(json(put(EXTRAS + "/" + cuota), """
                {"concepto": "Ingreso", "importe": 60, "fechaCargo": "%s", "plazos": 2, "frecuencia": "TRIMESTRAL",
                 "alcance": "HERMANOS", "hermanos": ["%s"], "version": %d}""".formatted(HOY, hermano, version)));
    }

    private String alta(Navegador n, String nombre, LocalDate fecha) throws Exception {
        // Sin fecha, el servidor pone la de hoy en Madrid (la validación usa UTC y rechaza «hoy» de madrugada).
        String f = fecha.equals(HOY) ? "null" : "\"" + fecha + "\"";
        MvcResult r = n.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba", "fechaAlta": %s}""".formatted(nombre, f)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
    }

    private long recibosDe(String hermano) {
        return jdbc.queryForObject("SELECT count(*) FROM recibo WHERE hermano_id = ?", Long.class, UUID.fromString(hermano));
    }

    private List<LocalDate> fechas(String hermano) {
        return jdbc.queryForList("SELECT fecha_inicio FROM recibo WHERE hermano_id = ? ORDER BY plazo", LocalDate.class,
                UUID.fromString(hermano));
    }

    private String formaDe(String hermano) {
        return jdbc.queryForObject("SELECT forma_pago FROM recibo WHERE hermano_id = ?", String.class,
                UUID.fromString(hermano));
    }

    private String cuotaDe(String hermano) {
        return jdbc.queryForObject("SELECT cuota_extraordinaria_id::text FROM cuota_extraordinaria_hermano WHERE "
                + "hermano_id = ?", String.class, UUID.fromString(hermano));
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

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder p, String cuerpo) {
        return p.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }

    private static int estado(MvcResult r) {
        return r.getResponse().getStatus();
    }

    private static String cuerpo(MvcResult r) throws Exception {
        return r.getResponse().getContentAsString();
    }

    private static String error(MvcResult r) throws Exception {
        return JsonPath.read(cuerpo(r), "$.error");
    }
}
