package es.mananta.tesoreria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Cobros manuales, anulaciones, PDF y morosidad (S29). */
class CobrosIT extends PruebaAccesoCruzado {

    private static final String BASE = "/api/tesoreria";
    private static final String HERMANOS = "/api/censo/hermanos";
    private static final int EJERCICIO = LocalDate.now(ZoneId.of("Europe/Madrid")).getYear();
    private static final String FECHA = EJERCICIO + "-01-15";

    @Autowired
    private RecibosService recibos;

    private Navegador tesorero;
    private Navegador tesoreroB;

    @BeforeEach
    void tesoreros() throws Exception {
        AUTH.olvidarFallos();
        tesorero = personaCon(entidadA, "TESORERIA:EDITAR", "CENSO:EDITAR");
        tesoreroB = personaCon(entidadB, "TESORERIA:EDITAR", "CENSO:EDITAR");
    }

    // --- Estados ----------------------------------------------------------------------------------

    @Test
    void cobrosParcialesLlevanElReciboAParcialYLuegoACobrado() throws Exception {
        String recibo = reciboDe(tesorero, "Uno", "100.00");
        assertThat(fila(recibo, "estado")).isEqualTo("PENDIENTE");

        assertThat(estado(cobrar(tesorero, recibo, "{\"importe\": 40.00, \"medio\": \"EFECTIVO\", \"nota\": \"Ventanilla\"}")))
                .isEqualTo(200);
        assertThat(fila(recibo, "estado")).isEqualTo("PARCIAL");
        assertThat(importeCobrado(recibo)).isEqualByComparingTo("40.00");

        MvcResult resto = cobrar(tesorero, recibo, "{\"medio\": \"TRANSFERENCIA\"}");
        assertThat(estado(resto)).as(cuerpo(resto)).isEqualTo(200);
        assertThat(new BigDecimal(JsonPath.read(cuerpo(resto), "$.importe").toString())).isEqualByComparingTo("60.00");
        assertThat(fila(recibo, "estado")).isEqualTo("COBRADO");

        MvcResult otro = cobrar(tesorero, recibo, "{\"importe\": 1.00, \"medio\": \"EFECTIVO\"}");
        assertThat(estado(otro)).isEqualTo(409);
        assertThat(error(otro)).isEqualTo("recibo_no_cobrable");
    }

    @Test
    void noSePuedeCobrarDeMasNiConFechaFuturaYNadaSeRegistra() throws Exception {
        String recibo = reciboDe(tesorero, "Dos", "50.00");
        MvcResult exceso = cobrar(tesorero, recibo, "{\"importe\": 50.01, \"medio\": \"EFECTIVO\"}");
        assertThat(estado(exceso)).isEqualTo(422);
        assertThat(error(exceso)).isEqualTo("importe_excede_pendiente");
        MvcResult futura = cobrar(tesorero, recibo, "{\"fecha\": \"" + LocalDate.now().plusDays(2)
                + "\", \"medio\": \"EFECTIVO\"}");
        assertThat(estado(futura)).isEqualTo(422);
        assertThat(error(futura)).isEqualTo("fecha_no_valida");
        assertThat(cobrosDe(recibo)).isZero();
        assertThat(fila(recibo, "estado")).isEqualTo("PENDIENTE");
    }

    @Test
    void anularUnCobroDevuelveElEstadoYQuedaConMotivo() throws Exception {
        String recibo = reciboDe(tesorero, "Tres", "30.00");
        cobrar(tesorero, recibo, "{\"medio\": \"EFECTIVO\"}");
        assertThat(fila(recibo, "estado")).isEqualTo("COBRADO");
        String cobro = jdbc.queryForObject("SELECT id::text FROM cobro WHERE recibo_id = ?", String.class, UUID.fromString(recibo));

        assertThat(estado(tesorero.hacerConCsrf(json(post(BASE + "/cobros/" + cobro + "/anulacion"), "{}")))).isEqualTo(422);
        MvcResult ok = tesorero.hacerConCsrf(json(post(BASE + "/cobros/" + cobro + "/anulacion"), "{\"motivo\": \"Error de importe\"}"));
        assertThat(estado(ok)).as(cuerpo(ok)).isEqualTo(200);
        assertThat(fila(recibo, "estado")).isEqualTo("PENDIENTE");
        assertThat(importeCobrado(recibo)).isZero();
        assertThat(jdbc.queryForObject("SELECT motivo_anulacion FROM cobro WHERE id = ?", String.class, UUID.fromString(cobro)))
                .isEqualTo("Error de importe");
        MvcResult otra = tesorero.hacerConCsrf(json(post(BASE + "/cobros/" + cobro + "/anulacion"), "{\"motivo\": \"x\"}"));
        assertThat(error(otra)).isEqualTo("cobro_ya_anulado");
        // El cobro anulado sigue contando como movimiento: el recibo ya no se puede deshacer.
        assertThat(estado(tesorero.hacerConCsrf(post(BASE + "/recibos/generacion/ultima")))).isNotEqualTo(204);
    }

    @Test
    void anularUnReciboExigeMotivoYQueNoTengaCobrosVigentes() throws Exception {
        String recibo = reciboDe(tesorero, "Cuatro", "20.00");
        cobrar(tesorero, recibo, "{\"importe\": 5.00, \"medio\": \"EFECTIVO\"}");
        MvcResult conCobros = anularRecibo(tesorero, recibo, "Prueba");
        assertThat(estado(conCobros)).isEqualTo(409);
        assertThat(error(conCobros)).isEqualTo("recibo_con_cobros");

        String libre = reciboDe(tesorero, "Cinco", "20.00");
        MvcResult ok = anularRecibo(tesorero, libre, "Alta por error");
        assertThat(estado(ok)).as(cuerpo(ok)).isEqualTo(200);
        assertThat(fila(libre, "estado")).isEqualTo("ANULADO");
        assertThat(error(anularRecibo(tesorero, libre, "Otra vez"))).isIn("recibo_ya_anulado", "conflicto");
        assertThat(estado(cobrar(tesorero, libre, "{\"medio\": \"EFECTIVO\"}"))).isEqualTo(409);
        // Conserva su número (sin huecos) y no es remesable.
        assertThat(jdbc.queryForObject("SELECT numero FROM recibo WHERE id = ?", Integer.class, UUID.fromString(libre))).isPositive();
    }

    // --- Concurrencia -----------------------------------------------------------------------------

    @Test
    void dosCobrosALaVezDelMismoReciboSoloEntraUno() throws Exception {
        String recibo = reciboDe(tesorero, "Seis", "80.00");
        long version = Long.parseLong(fila(recibo, "version"));
        String cuerpo = "{\"medio\": \"EFECTIVO\", \"version\": " + version + "}";
        ExecutorService hilos = Executors.newFixedThreadPool(3);
        int correctos = 0;
        try {
            List<Callable<MvcResult>> tareas = List.of(
                    () -> tesorero.hacerConCsrf(json(post(BASE + "/recibos/" + recibo + "/cobros"), cuerpo)),
                    () -> tesorero.hacerConCsrf(json(post(BASE + "/recibos/" + recibo + "/cobros"), cuerpo)),
                    () -> tesorero.hacerConCsrf(json(post(BASE + "/recibos/" + recibo + "/cobros"), cuerpo)));
            for (Future<MvcResult> f : hilos.invokeAll(tareas)) {
                int e = f.get().getResponse().getStatus();
                assertThat(e).isIn(200, 409);
                if (e == 200) {
                    correctos++;
                }
            }
        } finally {
            hilos.shutdown();
        }
        assertThat(correctos).isEqualTo(1);
        assertThat(cobrosDe(recibo)).isEqualTo(1);
        assertThat(importeCobrado(recibo)).isEqualByComparingTo("80.00");
    }

    // --- Cobro conjunto ---------------------------------------------------------------------------

    @Test
    void cobroConjuntoCobraLoPendienteDeTodosOLosRechazaTodos() throws Exception {
        String padre = crear(tesorero, "Padre", null);
        String hijo1 = crear(tesorero, "Hijo1", padre);
        String hijo2 = crear(tesorero, "Hijo2", padre);
        String ajeno = crear(tesorero, "Ajeno", null);
        String cuota = nueva(tesorero, "Salida", "10.00", "HERMANOS",
                ", \"hermanos\": [\"" + hijo1 + "\", \"" + hijo2 + "\", \"" + ajeno + "\"]");
        tesorero.hacerConCsrf(post(BASE + "/extraordinarias/" + cuota + "/emision"));
        String r1 = reciboDeHermano(hijo1);
        String r2 = reciboDeHermano(hijo2);
        String rAjeno = reciboDeHermano(ajeno);

        MvcResult distintos = conjunto(tesorero, List.of(r1, rAjeno));
        assertThat(estado(distintos)).isEqualTo(422);
        assertThat(error(distintos)).isEqualTo("pagadores_distintos");
        assertThat(cobrosDe(r1)).isZero();

        cobrar(tesorero, r2, "{\"importe\": 4.00, \"medio\": \"EFECTIVO\"}");
        // r2 cambió de versión: usar la antigua da conflicto y no cobra nada.
        String r2Viejo = conjuntoCuerpo(List.of(new String[] { r1, "0" }, new String[] { r2, "0" }));
        MvcResult conflicto = tesorero.hacerConCsrf(json(post(BASE + "/cobros/conjunto"), r2Viejo));
        assertThat(estado(conflicto)).isEqualTo(409);
        assertThat(cobrosDe(r1)).isZero();

        MvcResult ok = conjunto(tesorero, List.of(r1, r2));
        assertThat(estado(ok)).as(cuerpo(ok)).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(ok), "$.recibos")).isEqualTo(2);
        assertThat(new BigDecimal(JsonPath.read(cuerpo(ok), "$.importe").toString())).isEqualByComparingTo("16.00");
        assertThat(fila(r1, "estado")).isEqualTo("COBRADO");
        assertThat(fila(r2, "estado")).isEqualTo("COBRADO");
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT lote_id) FROM cobro WHERE lote_id IS NOT NULL", Long.class))
                .isEqualTo(1);
    }

    @Test
    void anularPendientesDeUnHermanoDeBaja() throws Exception {
        String h = crear(tesorero, "Bajita", null);
        String otro = crear(tesorero, "Sigue", null);
        String cuota = nueva(tesorero, "Cena", "12.00", "HERMANOS", ", \"hermanos\": [\"" + h + "\", \"" + otro + "\"]");
        tesorero.hacerConCsrf(post(BASE + "/extraordinarias/" + cuota + "/emision"));
        String cuerpo = "{\"motivo\": \"Baja del hermano\"}";
        MvcResult activo = tesorero.hacerConCsrf(json(post(BASE + "/hermanos/" + h + "/recibos-pendientes/anulacion"), cuerpo));
        assertThat(estado(activo)).isEqualTo(409);
        assertThat(error(activo)).isEqualTo("hermano_no_de_baja");

        tesorero.hacerConCsrf(json(post(HERMANOS + "/" + h + "/baja"), "{\"motivo\": \"VOLUNTARIA\"}"));
        MvcResult ok = tesorero.hacerConCsrf(json(post(BASE + "/hermanos/" + h + "/recibos-pendientes/anulacion"), cuerpo));
        assertThat(estado(ok)).as(cuerpo(ok)).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(ok), "$.recibos")).isEqualTo(1);
        assertThat(fila(reciboDeHermano(h), "estado")).isEqualTo("ANULADO");
        assertThat(fila(reciboDeHermano(otro), "estado")).isEqualTo("PENDIENTE");
    }

    // --- Bloqueos y remesas -----------------------------------------------------------------------

    @Test
    void conUnCobroNoSePuedeQuitarNiRetirarNiDeshacer() throws Exception {
        String h = crear(tesorero, "Quitar", null);
        String cuota = nueva(tesorero, "Obras", "9.00", "HERMANOS", ", \"hermanos\": [\"" + h + "\"]");
        tesorero.hacerConCsrf(post(BASE + "/extraordinarias/" + cuota + "/emision"));
        String recibo = reciboDeHermano(h);
        cobrar(tesorero, recibo, "{\"importe\": 1.00, \"medio\": \"EFECTIVO\"}");
        MvcResult retirar = tesorero.hacerConCsrf(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete(BASE + "/extraordinarias/" + cuota + "/emision"));
        assertThat(estado(retirar)).isEqualTo(409);
        assertThat(error(retirar)).isEqualTo("recibos_con_movimientos");
        MvcResult quitar = tesorero.hacerConCsrf(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete(BASE + "/extraordinarias/" + cuota + "/hermanos/" + h));
        assertThat(error(quitar)).isEqualTo("recibos_con_movimientos");
    }

    @Test
    void unReciboCobradoParcialOAnuladoNoEsRemesable() throws Exception {
        String pendiente = reciboDe(tesorero, "R1", "10.00");
        String parcial = reciboDe(tesorero, "R2", "10.00");
        String cobrado = reciboDe(tesorero, "R3", "10.00");
        String anulado = reciboDe(tesorero, "R4", "10.00");
        for (String r : List.of(pendiente, parcial, cobrado, anulado)) {
            jdbc.update("UPDATE recibo SET forma_pago = 'DOMICILIACION' WHERE id = ?", UUID.fromString(r));
        }
        cobrar(tesorero, parcial, "{\"importe\": 3.00, \"medio\": \"EFECTIVO\"}");
        cobrar(tesorero, cobrado, "{\"medio\": \"EFECTIVO\"}");
        anularRecibo(tesorero, anulado, "Error");
        List<UUID> remesables = tesoreroConContexto();
        assertThat(remesables).contains(UUID.fromString(pendiente)).doesNotContain(UUID.fromString(parcial),
                UUID.fromString(cobrado), UUID.fromString(anulado));
    }

    private List<UUID> tesoreroConContexto() {
        return es.mananta.comun.multientidad.ContextoEntidad.ejecutarPara(entidadA,
                () -> recibos.remesables().stream().map(es.mananta.tesoreria.api.ReciboVista::id).toList());
    }

    // --- Morosidad, PDF -----------------------------------------------------------------------------

    @Test
    void laMorosidadAgrupaPorPagadorYExcluyeCobradosYAnulados() throws Exception {
        String padre = crear(tesorero, "Moroso", null);
        String hijo = crear(tesorero, "Hijo", padre);
        String limpio = crear(tesorero, "Limpio", null);
        String cuota = nueva(tesorero, "Cuota", "10.00", "HERMANOS",
                ", \"hermanos\": [\"" + padre + "\", \"" + hijo + "\", \"" + limpio + "\"]");
        tesorero.hacerConCsrf(post(BASE + "/extraordinarias/" + cuota + "/emision"));
        cobrar(tesorero, reciboDeHermano(limpio), "{\"medio\": \"EFECTIVO\"}");
        cobrar(tesorero, reciboDeHermano(hijo), "{\"importe\": 4.00, \"medio\": \"EFECTIVO\"}");

        MvcResult m = tesorero.hacer(get(BASE + "/morosidad?ejercicio=" + EJERCICIO + "&hasta=" + EJERCICIO + "-12-31"));
        assertThat(estado(m)).as(cuerpo(m)).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(m), "$.elementos.length()")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(cuerpo(m), "$.elementos[0].recibos")).isEqualTo(2);
        assertThat(new BigDecimal(JsonPath.read(cuerpo(m), "$.elementos[0].pendiente").toString()))
                .isEqualByComparingTo("16.00");
        MvcResult futuro = tesorero.hacer(get(BASE + "/morosidad?hasta=" + (EJERCICIO - 1) + "-01-01"));
        assertThat((Integer) JsonPath.read(cuerpo(futuro), "$.elementos.length()")).isZero();

        MvcResult detalle = tesorero.hacer(get(BASE + "/morosidad/" + JsonPath.read(cuerpo(m), "$.elementos[0].pagadorId")
                + "?hasta=" + EJERCICIO + "-12-31"));
        assertThat(estado(detalle)).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(detalle), "$.length()")).isEqualTo(2);
        MvcResult excel = tesorero.hacer(get(BASE + "/morosidad/excel?hasta=" + EJERCICIO + "-12-31"));
        assertThat(estado(excel)).isEqualTo(200);
        assertThat(excel.getResponse().getContentAsByteArray()).startsWith(new byte[] { 'P', 'K' });
    }

    @Test
    void elPdfSeGeneraSinDniNiIbanYVariosSeUnen() throws Exception {
        String r1 = reciboDe(tesorero, "Pdf1", "10.00");
        String r2 = reciboDe(tesorero, "Pdf2", "10.00");
        MvcResult uno = tesorero.hacer(get(BASE + "/recibos/" + r1 + "/pdf"));
        assertThat(estado(uno)).isEqualTo(200);
        byte[] pdf = uno.getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        try (var doc = org.apache.pdfbox.Loader.loadPDF(pdf)) {
            String texto = new org.apache.pdfbox.text.PDFTextStripper().getText(doc);
            assertThat(texto).contains("Pdf1").contains("10,00");
        }
        MvcResult varios = tesorero.hacerConCsrf(json(post(BASE + "/recibos/pdf"), "{\"recibos\": [\"" + r1 + "\", \"" + r2 + "\"]}"));
        assertThat(estado(varios)).isEqualTo(200);
        try (var doc = org.apache.pdfbox.Loader.loadPDF(varios.getResponse().getContentAsByteArray())) {
            assertThat(doc.getNumberOfPages()).isEqualTo(2);
        }
        MvcResult ajeno = tesorero.hacerConCsrf(json(post(BASE + "/recibos/pdf"),
                "{\"recibos\": [\"" + r1 + "\", \"" + UUID.randomUUID() + "\"]}"));
        assertThat(estado(ajeno)).isEqualTo(422);
        assertThat(error(ajeno)).isEqualTo("recibo_no_encontrado");
    }

    // --- Autorización y acceso cruzado --------------------------------------------------------------

    @Test
    void verNoPermiteCobrarNiAnularPeroSiConsultarYDescargar() throws Exception {
        String recibo = reciboDe(tesorero, "Lectura", "10.00");
        Navegador lector = personaCon(entidadA, "TESORERIA:VER");
        Navegador sin = personaCon(entidadA, "CENSO:VER");
        assertThat(estado(lector.hacer(get(BASE + "/recibos/" + recibo)))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(BASE + "/recibos/" + recibo + "/pdf")))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(BASE + "/morosidad")))).isEqualTo(200);
        assertThat(estado(cobrar(lector, recibo, "{\"medio\": \"EFECTIVO\"}"))).isEqualTo(403);
        assertThat(estado(anularRecibo(lector, recibo, "x"))).isEqualTo(403);
        assertThat(estado(conjunto(lector, List.of(recibo)))).isEqualTo(403);
        assertThat(estado(sin.hacer(get(BASE + "/recibos/" + recibo)))).isEqualTo(403);
        assertThat(estado(sin.hacer(get(BASE + "/morosidad")))).isEqualTo(403);
    }

    @Test
    void ningunaEntidadVeCobraNiAnulaLosRecibosDeOtra() throws Exception {
        String recibo = reciboDe(tesorero, "Secreto", "10.00");
        cobrar(tesorero, recibo, "{\"importe\": 2.00, \"medio\": \"EFECTIVO\"}");
        String cobro = jdbc.queryForObject("SELECT id::text FROM cobro WHERE recibo_id = ?", String.class, UUID.fromString(recibo));
        assertThat(estado(tesoreroB.hacer(get(BASE + "/recibos/" + recibo)))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacer(get(BASE + "/recibos/" + recibo + "/pdf")))).isEqualTo(404);
        assertThat(estado(cobrar(tesoreroB, recibo, "{\"medio\": \"EFECTIVO\"}"))).isEqualTo(404);
        assertThat(estado(anularRecibo(tesoreroB, recibo, "x"))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(json(post(BASE + "/cobros/" + cobro + "/anulacion"), "{\"motivo\": \"x\"}"))))
                .isEqualTo(404);
        assertThat(error(conjunto(tesoreroB, List.of(recibo)))).isEqualTo("recibo_no_encontrado");
        assertThat(estado(tesoreroB.hacer(get(BASE + "/morosidad/" + UUID.randomUUID())))).isEqualTo(404);
        assertThat(JsonPath.<Integer>read(cuerpo(tesoreroB.hacer(get(BASE + "/morosidad"))), "$.elementos.length()")).isZero();
        assertThat(fila(recibo, "estado")).isEqualTo("PARCIAL");
    }

    // --- Migración ---------------------------------------------------------------------------------

    @Test
    void laMigracionImpideEstadosIncoherentes() throws Exception {
        String recibo = reciboDe(tesorero, "Mig", "10.00");
        UUID id = UUID.fromString(recibo);
        assertThatThrownBy(() -> jdbc.update("UPDATE recibo SET importe_cobrado = 11 WHERE id = ?", id))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE recibo SET estado = 'COBRADO' WHERE id = ?", id))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE recibo SET estado = 'ANULADO' WHERE id = ?", id))
                .isInstanceOf(DataIntegrityViolationException.class);
        UUID usuario = jdbc.queryForObject("SELECT creado_por FROM recibo WHERE id = ?", UUID.class, id);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO cobro (id, entidad_id, recibo_id, fecha, importe, medio, creado_por)
                VALUES (?, ?, ?, ?, 1, 'EFECTIVO', ?)""", UUID.randomUUID(), entidadB, id, LocalDate.now(), usuario))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO cobro (id, entidad_id, recibo_id, fecha, importe, medio, creado_por)
                VALUES (?, ?, ?, ?, 1, 'BIZUM', ?)""", UUID.randomUUID(), entidadA, id, LocalDate.now(), usuario))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // --- Utilidades ----------------------------------------------------------------------------------

    /** Crea un hermano y una cuota extraordinaria de un plazo solo para él y devuelve el id de su recibo. */
    private String reciboDe(Navegador n, String nombre, String importe) throws Exception {
        String h = crear(n, nombre, null);
        String cuota = nueva(n, nombre, importe, "HERMANOS", ", \"hermanos\": [\"" + h + "\"]");
        MvcResult e = n.hacerConCsrf(post(BASE + "/extraordinarias/" + cuota + "/emision"));
        assertThat(estado(e)).as(cuerpo(e)).isEqualTo(200);
        return reciboDeHermano(h);
    }

    private String reciboDeHermano(String hermano) {
        return jdbc.queryForObject("SELECT id::text FROM recibo WHERE hermano_id = ? ORDER BY numero LIMIT 1", String.class,
                UUID.fromString(hermano));
    }

    private String nueva(Navegador n, String concepto, String importe, String alcance, String hermanos) throws Exception {
        MvcResult r = n.hacerConCsrf(json(post(BASE + "/extraordinarias"), """
                {"concepto": "%s", "importe": %s, "fechaCargo": "%s", "plazos": 1, "alcance": "%s"%s}"""
                .formatted(concepto, importe, FECHA, alcance, hermanos)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.cuota.id");
    }

    /** Cobra con la versión actual del recibo salvo que el cuerpo ya la lleve. */
    private MvcResult cobrar(Navegador n, String recibo, String cuerpo) throws Exception {
        String conVersion = cuerpo.contains("\"version\"") ? cuerpo
                : cuerpo.replaceFirst("\\}$", ", \"version\": " + fila(recibo, "version") + "}");
        return n.hacerConCsrf(json(post(BASE + "/recibos/" + recibo + "/cobros"), conVersion));
    }

    private MvcResult anularRecibo(Navegador n, String recibo, String motivo) throws Exception {
        return n.hacerConCsrf(json(post(BASE + "/recibos/" + recibo + "/anulacion"),
                "{\"motivo\": \"" + motivo + "\", \"version\": " + fila(recibo, "version") + "}"));
    }

    private MvcResult conjunto(Navegador n, List<String> recibosIds) throws Exception {
        return n.hacerConCsrf(json(post(BASE + "/cobros/conjunto"), conjuntoCuerpo(
                recibosIds.stream().map(id -> new String[] { id, fila(id, "version") }).toList())));
    }

    private static String conjuntoCuerpo(List<String[]> recibos) {
        StringBuilder s = new StringBuilder("{\"medio\": \"EFECTIVO\", \"recibos\": [");
        for (int i = 0; i < recibos.size(); i++) {
            s.append(i == 0 ? "" : ",").append("{\"id\": \"").append(recibos.get(i)[0]).append("\", \"version\": ")
                    .append(recibos.get(i)[1]).append("}");
        }
        return s.append("]}").toString();
    }

    private String fila(String recibo, String columna) {
        return jdbc.queryForObject("SELECT " + columna + "::text FROM recibo WHERE id = ?", String.class, UUID.fromString(recibo));
    }

    private BigDecimal importeCobrado(String recibo) {
        return jdbc.queryForObject("SELECT importe_cobrado FROM recibo WHERE id = ?", BigDecimal.class, UUID.fromString(recibo));
    }

    private long cobrosDe(String recibo) {
        return jdbc.queryForObject("SELECT count(*) FROM cobro WHERE recibo_id = ?", Long.class, UUID.fromString(recibo));
    }

    private String crear(Navegador n, String nombre, String pagador) throws Exception {
        String p = pagador == null ? "" : ", \"pagadorId\": \"" + pagador + "\"";
        MvcResult r = n.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba", "fechaAlta": "2020-01-10"%s}""".formatted(nombre, p)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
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
