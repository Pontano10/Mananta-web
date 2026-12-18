package es.mananta.tesoreria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.dhatim.fastexcel.reader.Cell;
import org.dhatim.fastexcel.reader.CellType;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.Row;
import org.dhatim.fastexcel.reader.Sheet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Informes de tesorería (S35): cuadre con el libro y el cierre, morosidad por antigüedad, descargas y aislamiento. */
class InformesIT extends PruebaAccesoCruzado {

    private static final String BASE = "/api/tesoreria";
    private static final String INFORMES = BASE + "/informes";
    private static final String HERMANOS = "/api/censo/hermanos";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final LocalDate HOY = LocalDate.now(MADRID);
    private static final int EJERCICIO = HOY.getYear();
    private static final int ANTERIOR = EJERCICIO - 1;

    private Navegador tesorero;
    private Navegador tesoreroB;

    @BeforeEach
    void tesoreros() throws Exception {
        AUTH.olvidarFallos();
        tesorero = personaCon(entidadA, "TESORERIA:EDITAR", "CENSO:EDITAR");
        tesoreroB = personaCon(entidadB, "TESORERIA:EDITAR", "CENSO:EDITAR");
    }

    // --- Cuenta de ingresos y gastos --------------------------------------------------------------

    @Test
    void laCuentaDeIngresosYGastosCuadraConElLibroYConElEjercicioAnterior() throws Exception {
        String caja = cuenta("Caja");
        String banco = cuenta("Banco");
        cambiarApertura(caja, "0.00", ANTERIOR);
        crearMovimiento("INGRESO", ANTERIOR + "-06-15", caja, null, categoria("Donativos"), "200.00", "Donativo antiguo");
        crearMovimiento("INGRESO", hoy(), caja, null, categoria("Donativos"), "100.10", "Donativo");
        crearMovimiento("GASTO", hoy(), banco, null, categoria("Flores y cera"), "30.05", "Flores");
        crearMovimiento("TRASPASO", hoy(), caja, banco, null, "50.00", "Caja al banco");
        String recibo = reciboDe("Uno", "100.00");
        cobrar(recibo, "{\"importe\": 40.00, \"medio\": \"EFECTIVO\"}");
        String cobro = jdbc.queryForObject("SELECT id::text FROM cobro WHERE recibo_id = ?", String.class,
                UUID.fromString(recibo));
        MvcResult anular = tesorero.hacerConCsrf(json(post(BASE + "/cobros/" + cobro + "/anulacion"), "{\"motivo\": \"Error\"}"));
        assertThat(estado(anular)).as(cuerpo(anular)).isEqualTo(200);
        cobrar(recibo, "{\"importe\": 25.00, \"medio\": \"TRANSFERENCIA\"}");
        archivar(BASE + "/categorias-movimiento/" + categoria("Seguros"));
        archivar(BASE + "/categorias-movimiento/" + categoria("Flores y cera"));

        MvcResult r = tesorero.hacer(get(INFORMES + "/resultados"));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        String informe = cuerpo(r);
        assertThat((Integer) JsonPath.read(informe, "$.ejercicio")).isEqualTo(EJERCICIO);
        assertThat((Boolean) JsonPath.read(informe, "$.provisional")).isTrue();
        assertThat((Integer) JsonPath.read(informe, "$.anterior")).isEqualTo(ANTERIOR);
        // Rectificación: 40 − 40 + 25; los traspasos no cuentan.
        assertThat(importe(informe, "$.totalIngresos")).isEqualByComparingTo("125.10");
        assertThat(importe(informe, "$.totalGastos")).isEqualByComparingTo("30.05");
        assertThat(importe(informe, "$.resultado")).isEqualByComparingTo("95.05");
        assertThat(importe(informe, "$.ingresosAnterior")).isEqualByComparingTo("200.00");
        assertThat(importe(informe, "$.resultadoAnterior")).isEqualByComparingTo("200.00");
        assertThat(importe(informe, "$.ingresos[?(@.nombre == 'Cuotas extraordinarias')].importe"))
                .isEqualByComparingTo("25.00");
        assertThat(importe(informe, "$.ingresos[?(@.nombre == 'Donativos')].porcentaje")).isEqualByComparingTo("80.0");
        assertThat(importe(informe, "$.ingresos[?(@.nombre == 'Donativos')].anterior")).isEqualByComparingTo("200.00");
        assertThat(importe(informe, "$.ingresos[?(@.nombre == 'Donativos')].diferencia")).isEqualByComparingTo("-99.90");
        assertThat(importe(informe, "$.ingresos[?(@.nombre == 'Donativos')].variacion")).isEqualByComparingTo("-50.0");
        assertThat(JsonPath.<List<String>>read(informe, "$.gastos[*].nombre")).doesNotContain("Seguros")
                .contains("Flores y cera");
        assertThat(JsonPath.<List<Boolean>>read(informe, "$.gastos[?(@.nombre == 'Flores y cera')].archivada"))
                .containsExactly(true);

        // Cuadra con el libro y el resumen del ejercicio.
        String libro = cuerpo(tesorero.hacer(get(BASE + "/movimientos")));
        assertThat(importe(libro, "$.resultado")).isEqualByComparingTo("95.05");
        String ejercicio = cuerpo(tesorero.hacer(get(BASE + "/ejercicios/" + EJERCICIO)));
        assertThat(importe(ejercicio, "$.ingresos")).isEqualByComparingTo("125.10");

        // Meses: 12, sumando el total y con el acumulado final igual al resultado.
        List<Object> meses = JsonPath.read(informe, "$.meses");
        assertThat(meses).hasSize(12);
        BigDecimal suma = JsonPath.<List<Object>>read(informe, "$.meses[*].ingresos").stream()
                .map(v -> new BigDecimal(v.toString())).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(suma).isEqualByComparingTo("125.10");
        assertThat(importe(informe, "$.meses[11].acumulado")).isEqualByComparingTo("95.05");

        // Solo una cuenta.
        String soloCaja = cuerpo(tesorero.hacer(get(INFORMES + "/resultados?cuenta=" + caja)));
        assertThat(importe(soloCaja, "$.totalIngresos")).isEqualByComparingTo("100.10");
        assertThat(importe(soloCaja, "$.totalGastos")).isEqualByComparingTo("0.00");
        assertThat((String) JsonPath.read(soloCaja, "$.cuentaNombre")).isEqualTo("Caja");

        // El ejercicio anterior, sin anterior a él.
        String previo = cuerpo(tesorero.hacer(get(INFORMES + "/resultados?ejercicio=" + ANTERIOR)));
        assertThat((Object) JsonPath.read(previo, "$.anterior")).isNull();
        assertThat((Object) JsonPath.read(previo, "$.ingresos[0].diferencia")).isNull();

        // Un ejercicio sin datos no se crea al consultarlo.
        MvcResult inexistente = tesorero.hacer(get(INFORMES + "/resultados?ejercicio=" + (EJERCICIO - 6)));
        assertThat(estado(inexistente)).isEqualTo(404);
        assertThat(error(inexistente)).isEqualTo("ejercicio_no_encontrado");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ejercicio_contable WHERE entidad_id = ? AND ejercicio = ?",
                Long.class, entidadA, EJERCICIO - 6)).isZero();
    }

    // --- Estado de tesorería ----------------------------------------------------------------------

    @Test
    void elEstadoDeTesoreriaCuadraConLosSaldosYLoPendiente() throws Exception {
        String caja = cuenta("Caja");
        String banco = cuenta("Banco");
        cambiarApertura(banco, "1000.00", null);
        crearMovimiento("INGRESO", hoy(), caja, null, categoria("Donativos"), "100.00", "Donativo");
        crearMovimiento("GASTO", hoy(), banco, null, categoria("Flores y cera"), "30.00", "Flores");
        crearMovimiento("TRASPASO", hoy(), caja, banco, null, "50.00", "Caja al banco");
        reciboDe("Dos", "80.00");
        String tres = reciboDe("Tres", "50.00");
        cobrar(tres, "{\"importe\": 30.00, \"medio\": \"EFECTIVO\"}");
        String proveedor = proveedor("Floristería");
        MvcResult factura = crearFactura(proveedor, "F-1", hoy(), HOY.plusDays(10).toString(), "45.50");
        assertThat(estado(factura)).as(cuerpo(factura)).isEqualTo(201);

        MvcResult r = tesorero.hacer(get(INFORMES + "/estado"));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        String informe = cuerpo(r);
        assertThat(importe(informe, "$.cuentas[?(@.nombre == 'Caja')].ingresos")).isEqualByComparingTo("130.00");
        assertThat(importe(informe, "$.cuentas[?(@.nombre == 'Caja')].traspasosSalida")).isEqualByComparingTo("50.00");
        assertThat(importe(informe, "$.cuentas[?(@.nombre == 'Caja')].saldoFinal")).isEqualByComparingTo("80.00");
        assertThat(importe(informe, "$.cuentas[?(@.nombre == 'Banco')].inicial")).isEqualByComparingTo("1000.00");
        assertThat(importe(informe, "$.cuentas[?(@.nombre == 'Banco')].traspasosEntrada")).isEqualByComparingTo("50.00");
        assertThat(importe(informe, "$.cuentas[?(@.nombre == 'Banco')].saldoFinal")).isEqualByComparingTo("1020.00");
        assertThat(importe(informe, "$.total.saldoFinal")).isEqualByComparingTo("1100.00");
        assertThat((Integer) JsonPath.read(informe, "$.recibosPendientes")).isEqualTo(2);
        assertThat(importe(informe, "$.pendienteCobro")).isEqualByComparingTo("100.00");
        assertThat(importe(informe, "$.vencidoCobro")).isLessThanOrEqualTo(new BigDecimal("100.00"));
        assertThat((Integer) JsonPath.read(informe, "$.facturasPendientes")).isEqualTo(1);
        assertThat(importe(informe, "$.pendientePago")).isEqualByComparingTo("45.50");
        assertThat(importe(informe, "$.vencidoPago")).isEqualByComparingTo("0.00");
        assertThat(importe(informe, "$.posicionNeta")).isEqualByComparingTo("1154.50");

        // Mismo saldo que la pantalla de ejercicios.
        String ejercicio = cuerpo(tesorero.hacer(get(BASE + "/ejercicios/" + EJERCICIO)));
        assertThat(importe(ejercicio, "$.saldos[?(@.nombre == 'Banco')].saldoFinal")).isEqualByComparingTo("1020.00");
        assertThat(importe(ejercicio, "$.saldos[?(@.nombre == 'Caja')].saldoFinal")).isEqualByComparingTo("80.00");
    }

    // --- Comparativa y cierre ---------------------------------------------------------------------

    @Test
    void laComparativaCuadraConElCierreYMarcaLoProvisional() throws Exception {
        String caja = cuenta("Caja");
        cambiarApertura(caja, "10.00", ANTERIOR);
        crearMovimiento("INGRESO", ANTERIOR + "-06-15", caja, null, categoria("Donativos"), "100.00", "Donativo");
        MvcResult cierre = tesorero.hacerConCsrf(json(post(BASE + "/ejercicios/" + ANTERIOR + "/cierre"),
                "{\"confirmacion\": \"CERRAR " + ANTERIOR + "\"}"));
        assertThat(estado(cierre)).as(cuerpo(cierre)).isEqualTo(200);
        crearMovimiento("GASTO", hoy(), caja, null, categoria("Flores y cera"), "20.00", "Flores");
        reciboDe("Cuatro", "15.00");

        MvcResult r = tesorero.hacer(get(INFORMES + "/comparativa"));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        String c = cuerpo(r);
        assertThat(JsonPath.<List<Integer>>read(c, "$.ejercicios[*].ejercicio")).containsExactly(ANTERIOR, EJERCICIO);
        assertThat(JsonPath.<List<Boolean>>read(c, "$.ejercicios[*].provisional")).containsExactly(false, true);
        BigDecimal saldoCierre = jdbc.queryForObject("SELECT sum(saldo_final) FROM saldo_ejercicio WHERE entidad_id = ? AND ejercicio = ?",
                BigDecimal.class, entidadA, ANTERIOR);
        assertThat(importe(c, "$.ejercicios[0].saldoFinal")).isEqualByComparingTo(saldoCierre)
                .isEqualByComparingTo("110.00");
        assertThat(importe(c, "$.ejercicios[1].saldoFinal")).isEqualByComparingTo("90.00");
        assertThat(importe(c, "$.ejercicios[1].resultado")).isEqualByComparingTo("-20.00");
        assertThat((Integer) JsonPath.read(c, "$.ejercicios[1].hermanosConRecibos")).isEqualTo(1);
        assertThat(JsonPath.<List<Object>>read(c, "$.ingresos[?(@.nombre == 'Donativos')].importes[*]").stream()
                .map(v -> new BigDecimal(v.toString())).toList()).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("100.00"), BigDecimal.ZERO);
        String resultadosAnterior = cuerpo(tesorero.hacer(get(INFORMES + "/resultados?ejercicio=" + ANTERIOR)));
        assertThat((Boolean) JsonPath.read(resultadosAnterior, "$.provisional")).isFalse();

        MvcResult muchos = tesorero.hacer(get(INFORMES + "/comparativa?desde=" + (EJERCICIO - 5) + "&hasta=" + EJERCICIO));
        assertThat(estado(muchos)).isEqualTo(400);
        assertThat(error(muchos)).isEqualTo("demasiados_ejercicios");
        assertThat(estado(tesorero.hacer(get(INFORMES + "/comparativa?desde=" + EJERCICIO + "&hasta=" + ANTERIOR))))
                .isEqualTo(422);
        assertThat(error(tesorero.hacer(get(INFORMES + "/comparativa?desde=" + (EJERCICIO - 4) + "&hasta=" + (EJERCICIO - 3)))))
                .isEqualTo("ejercicio_no_encontrado");
        // Años extremos: se rechazan sin recorrerlos (antes, un bucle sin fin que colgaba el servidor).
        assertThat(estado(tesorero.hacer(get(INFORMES + "/comparativa?desde=-2147483648&hasta=2147483647"))))
                .isEqualTo(422);
        assertThat(estado(tesorero.hacer(get(INFORMES + "/comparativa?desde=-2147483648&hasta=" + EJERCICIO))))
                .isEqualTo(422);
    }

    // --- Morosidad --------------------------------------------------------------------------------

    @Test
    void laMorosidadSeRepartePorAntiguedadYSeDescargaEnPdf() throws Exception {
        String h = crearHermano("Moroso");
        int[] dias = { 10, 60, 200, 400 };
        String[] importes = { "10.00", "20.00", "30.00", "40.00" };
        for (int i = 0; i < dias.length; i++) {
            emitir("Cuota " + i, importes[i], h);
        }
        List<UUID> recibos = jdbc.queryForList("SELECT id FROM recibo WHERE hermano_id = ? ORDER BY importe", UUID.class,
                UUID.fromString(h));
        for (int i = 0; i < recibos.size(); i++) {
            LocalDate fecha = HOY.minusDays(dias[i]);
            jdbc.update("UPDATE recibo SET fecha_inicio = ?, fecha_fin = ? WHERE id = ?", fecha, fecha, recibos.get(i));
        }
        String m = cuerpo(tesorero.hacer(get(BASE + "/morosidad?hasta=" + hoy())));
        assertThat(importe(m, "$.elementos[0].hasta30")).isEqualByComparingTo("10.00");
        assertThat(importe(m, "$.elementos[0].hasta90")).isEqualByComparingTo("20.00");
        assertThat(importe(m, "$.elementos[0].hasta365")).isEqualByComparingTo("30.00");
        assertThat(importe(m, "$.elementos[0].masDeUnAnio")).isEqualByComparingTo("40.00");
        assertThat(importe(m, "$.elementos[0].pendiente")).isEqualByComparingTo("100.00");
        assertThat(importe(m, "$.masDeUnAnio")).isEqualByComparingTo("40.00");
        assertThat(importe(m, "$.totalPendiente")).isEqualByComparingTo("100.00");
        assertThat((Integer) JsonPath.read(m, "$.total")).isEqualTo(1);

        MvcResult pdf = tesorero.hacer(get(BASE + "/morosidad/pdf?hasta=" + hoy()));
        assertThat(estado(pdf)).as(cuerpo(pdf)).isEqualTo(200);
        assertThat(textoPdf(pdf)).contains("Morosidad por pagador").contains("Moroso Prueba").contains("40,00")
                .contains("100,00");
        List<List<Object>> excel = leerExcel(tesorero.hacer(get(BASE + "/morosidad/excel?hasta=" + hoy())), 0);
        assertThat(excel.get(0)).contains("Más de un año (€)");
        assertThat((BigDecimal) excel.get(1).get(7)).isEqualByComparingTo("40");
    }

    // --- Descargas --------------------------------------------------------------------------------

    @Test
    void losInformesSeDescarganEnExcelYPdfConLimiteYAuditoria() throws Exception {
        String caja = cuenta("Caja");
        crearMovimiento("INGRESO", hoy(), caja, null, categoria("Donativos"), "100.10", "Donativo de prueba");

        MvcResult pdf = tesorero.hacer(get(INFORMES + "/resultados/pdf?meses=true"));
        assertThat(estado(pdf)).as(cuerpo(pdf)).isEqualTo(200);
        assertThat(pdf.getResponse().getContentType()).isEqualTo("application/pdf");
        assertThat(pdf.getResponse().getHeader("Content-Disposition")).contains("attachment")
                .contains("ingresos-y-gastos-" + EJERCICIO + ".pdf");
        assertThat(textoPdf(pdf)).contains("Cuenta de ingresos y gastos").contains("PROVISIONAL").contains("Donativos")
                .contains("100,10").contains("Por meses");

        MvcResult excel = tesorero.hacer(get(INFORMES + "/resultados/excel"));
        List<List<Object>> ingresos = leerExcel(excel, 0);
        assertThat(ingresos.get(0)).contains("Categoría", "Importe (€)");
        List<Object> donativos = ingresos.stream().filter(f -> "Donativos".equals(f.get(0))).findFirst().orElseThrow();
        // Número de verdad, no texto.
        assertThat((BigDecimal) donativos.get(2)).isEqualByComparingTo("100.10");

        assertThat(textoPdf(tesorero.hacer(get(INFORMES + "/estado/pdf")))).contains("Estado de tesorería")
                .contains("Posición neta");
        assertThat(textoPdf(tesorero.hacer(get(INFORMES + "/comparativa/pdf")))).contains("Comparativa entre ejercicios");
        assertThat(estado(tesorero.hacer(get(INFORMES + "/estado/word")))).isEqualTo(404);

        List<List<Object>> libro = leerExcel(tesorero.hacer(get(BASE + "/movimientos/excel")), 0);
        assertThat(libro).hasSize(2);
        assertThat(libro.get(1)).contains("Donativo de prueba", "Ingreso", "Manual");

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM auditoria WHERE entidad_id = ? AND accion = 'informe_tesoreria.exportar'""",
                Long.class, entidadA)).isEqualTo(5);
        // 10 descargas por minuto entre todos los informes: ya van 5 (el 404 no cuenta); la undécima, 429.
        int ultimo = 0;
        for (int i = 0; i < 6; i++) {
            ultimo = estado(tesorero.hacer(get(INFORMES + "/estado/excel")));
        }
        assertThat(ultimo).isEqualTo(429);
    }

    @Test
    void elLibroEnExcelTieneUnLimiteDeFilas() throws Exception {
        String caja = cuenta("Caja");
        String donativos = categoria("Donativos");
        String primero = crearMovimiento("INGRESO", hoy(), caja, null, donativos, "1.00", "Primero");
        UUID autor = jdbc.queryForObject("SELECT creado_por FROM movimiento WHERE id = ?", UUID.class,
                UUID.fromString(primero));
        int ejercicio = jdbc.queryForObject("SELECT ejercicio FROM ejercicio_contable WHERE entidad_id = ? AND ? BETWEEN inicio AND fin",
                Integer.class, entidadA, HOY);
        jdbc.update("""
                INSERT INTO movimiento (id, entidad_id, ejercicio, fecha, tipo, cuenta_id, categoria_id, importe, concepto,
                       origen, creado_por)
                SELECT gen_random_uuid(), ?, ?, ?, 'INGRESO', ?, ?, 1.00, 'Fila ' || g, 'MANUAL', ?
                  FROM generate_series(1, 20000) g""", entidadA, ejercicio, HOY, UUID.fromString(caja),
                UUID.fromString(donativos), autor);
        MvcResult r = tesorero.hacer(get(BASE + "/movimientos/excel"));
        assertThat(estado(r)).isEqualTo(422);
        assertThat(error(r)).isEqualTo("demasiadas_filas");
        // Con un filtro que lo acota, sí.
        assertThat(estado(tesorero.hacer(get(BASE + "/movimientos/excel?q=Fila%2019999")))).isEqualTo(200);
    }

    // --- Autorización y aislamiento ---------------------------------------------------------------

    @Test
    void conVerSeConsultaYDescargaYSinPermisoNo() throws Exception {
        Navegador lector = personaCon(entidadA, "TESORERIA:VER");
        Navegador sin = personaCon(entidadA, "CENSO:VER");
        for (String ruta : List.of(INFORMES + "/resultados", INFORMES + "/estado", INFORMES + "/comparativa",
                INFORMES + "/resultados/pdf", INFORMES + "/estado/excel", BASE + "/morosidad/pdf",
                BASE + "/movimientos/excel")) {
            MvcResult r = lector.hacer(get(ruta));
            assertThat(estado(r)).as(ruta + " " + cuerpo(r)).isEqualTo(200);
            assertThat(estado(sin.hacer(get(ruta)))).as(ruta).isEqualTo(403);
        }
    }

    @Test
    void ningunaEntidadVeEnSusInformesNadaDeOtra() throws Exception {
        String caja = cuenta("Caja");
        crearMovimiento("INGRESO", hoy(), caja, null, categoria("Donativos"), "500.00", "Donativo de A");
        reciboDe("DeudorA", "70.00");
        crearFactura(proveedor("Proveedor de A"), "A-1", hoy(), null, "33.00");

        String resultados = cuerpo(tesoreroB.hacer(get(INFORMES + "/resultados")));
        assertThat(importe(resultados, "$.totalIngresos")).isEqualByComparingTo("0.00");
        String estadoB = cuerpo(tesoreroB.hacer(get(INFORMES + "/estado")));
        assertThat(importe(estadoB, "$.total.saldoFinal")).isEqualByComparingTo("0.00");
        assertThat(importe(estadoB, "$.pendienteCobro")).isEqualByComparingTo("0.00");
        assertThat(importe(estadoB, "$.pendientePago")).isEqualByComparingTo("0.00");
        String comparativa = cuerpo(tesoreroB.hacer(get(INFORMES + "/comparativa")));
        assertThat(importe(comparativa, "$.ejercicios[0].ingresos")).isEqualByComparingTo("0.00");
        assertThat(cuerpo(tesoreroB.hacer(get(BASE + "/morosidad")))).doesNotContain("DeudorA");
        // La cuenta de A como filtro de B.
        assertThat(error(tesoreroB.hacer(get(INFORMES + "/resultados?cuenta=" + caja)))).isEqualTo("cuenta_no_valida");
        assertThat(textoPdf(tesoreroB.hacer(get(INFORMES + "/estado/pdf")))).doesNotContain("500,00");
        List<List<Object>> libroB = leerExcel(tesoreroB.hacer(get(BASE + "/movimientos/excel")), 0);
        assertThat(libroB).hasSize(1);
        // Y lo de A sigue igual tras añadir datos en B.
        String cajaB = JsonPath.<List<String>>read(cuerpo(tesoreroB.hacer(get(BASE + "/cuentas"))),
                "$[?(@.nombre == 'Caja')].id").get(0);
        String donativosB = JsonPath.<List<String>>read(cuerpo(tesoreroB.hacer(get(BASE + "/categorias-movimiento"))),
                "$[?(@.nombre == 'Donativos')].id").get(0);
        MvcResult deB = tesoreroB.hacerConCsrf(json(post(BASE + "/movimientos"),
                cuerpoMovimiento("INGRESO", hoy(), cajaB, null, donativosB, "7.00", "Donativo de B")));
        assertThat(estado(deB)).as(cuerpo(deB)).isEqualTo(201);
        assertThat(importe(cuerpo(tesorero.hacer(get(INFORMES + "/resultados"))), "$.totalIngresos"))
                .isEqualByComparingTo("500.00");
    }

    // --- Ayudas -----------------------------------------------------------------------------------

    private static String hoy() {
        return HOY.toString();
    }

    private static String textoPdf(MvcResult r) throws Exception {
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        byte[] pdf = r.getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        try (var doc = org.apache.pdfbox.Loader.loadPDF(pdf)) {
            return new org.apache.pdfbox.text.PDFTextStripper().getText(doc);
        }
    }

    /** Filas de una hoja: números como BigDecimal y el resto como texto. */
    private static List<List<Object>> leerExcel(MvcResult resultado, int hoja) throws Exception {
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(200);
        try (ReadableWorkbook libro = new ReadableWorkbook(
                new ByteArrayInputStream(resultado.getResponse().getContentAsByteArray()))) {
            Sheet s = libro.getSheet(hoja).orElseThrow();
            List<List<Object>> filas = new ArrayList<>();
            for (Row fila : s.read()) {
                List<Object> celdas = new ArrayList<>();
                for (int i = 0; i < fila.getCellCount(); i++) {
                    Cell celda = fila.getCell(i);
                    celdas.add(celda == null ? null
                            : celda.getType() == CellType.NUMBER ? celda.asNumber() : celda.getText());
                }
                filas.add(celdas);
            }
            return filas;
        }
    }

    private String cuenta(String nombre) throws Exception {
        String lista = cuerpo(tesorero.hacer(get(BASE + "/cuentas")));
        return JsonPath.<List<String>>read(lista, "$[?(@.nombre == '" + nombre + "')].id").get(0);
    }

    private String categoria(String nombre) throws Exception {
        String lista = cuerpo(tesorero.hacer(get(BASE + "/categorias-movimiento")));
        return JsonPath.<List<String>>read(lista, "$[?(@.nombre == '" + nombre + "')].id").get(0);
    }

    private void cambiarApertura(String cuenta, String saldo, Integer ejercicio) throws Exception {
        String lista = cuerpo(tesorero.hacer(get(BASE + "/cuentas")));
        String tipo = JsonPath.<List<String>>read(lista, "$[?(@.id == '" + cuenta + "')].tipo").get(0);
        String nombre = JsonPath.<List<String>>read(lista, "$[?(@.id == '" + cuenta + "')].nombre").get(0);
        String uso = JsonPath.<List<String>>read(lista, "$[?(@.id == '" + cuenta + "')].uso").get(0);
        Number version = JsonPath.<List<Number>>read(lista, "$[?(@.id == '" + cuenta + "')].version").get(0);
        MvcResult r = tesorero.hacerConCsrf(json(put(BASE + "/cuentas/" + cuenta), """
                {"tipo": "%s", "nombre": "%s", "uso": %s, "saldoApertura": %s, "ejercicioApertura": %s, "version": %d}"""
                .formatted(tipo, nombre, uso == null ? "null" : "\"" + uso + "\"", saldo,
                        ejercicio == null ? "null" : ejercicio, version.longValue())));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
    }

    private void archivar(String ruta) throws Exception {
        MvcResult r = tesorero.hacerConCsrf(json(post(ruta + "/archivo"), "{\"archivada\": true}"));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
    }

    private static String cuerpoMovimiento(String tipo, String fecha, String cuenta, String destino, String categoria,
            String importe, String concepto) {
        return """
                {"tipo": "%s", "fecha": "%s", "cuentaId": "%s", "cuentaDestinoId": %s, "categoriaId": %s,
                 "importe": %s, "concepto": "%s"}""".formatted(tipo, fecha, cuenta,
                destino == null ? "null" : "\"" + destino + "\"", categoria == null ? "null" : "\"" + categoria + "\"",
                importe, concepto);
    }

    private String crearMovimiento(String tipo, String fecha, String cuenta, String destino, String categoria,
            String importe, String concepto) throws Exception {
        MvcResult r = tesorero.hacerConCsrf(json(post(BASE + "/movimientos"),
                cuerpoMovimiento(tipo, fecha, cuenta, destino, categoria, importe, concepto)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
    }

    /** Un hermano con un recibo extraordinario de un plazo; devuelve el id del recibo. */
    private String reciboDe(String nombre, String importe) throws Exception {
        String h = crearHermano(nombre);
        emitir(nombre, importe, h);
        return jdbc.queryForObject("SELECT id::text FROM recibo WHERE hermano_id = ? ORDER BY numero LIMIT 1", String.class,
                UUID.fromString(h));
    }

    private void emitir(String concepto, String importe, String hermano) throws Exception {
        MvcResult r = tesorero.hacerConCsrf(json(post(BASE + "/extraordinarias"), """
                {"concepto": "%s", "importe": %s, "fechaCargo": "%s", "plazos": 1, "alcance": "HERMANOS",
                 "hermanos": ["%s"]}""".formatted(concepto, importe, EJERCICIO + "-01-15", hermano)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        String cuota = JsonPath.read(cuerpo(r), "$.cuota.id");
        MvcResult e = tesorero.hacerConCsrf(post(BASE + "/extraordinarias/" + cuota + "/emision"));
        assertThat(estado(e)).as(cuerpo(e)).isEqualTo(200);
    }

    private void cobrar(String recibo, String cuerpo) throws Exception {
        String version = jdbc.queryForObject("SELECT version::text FROM recibo WHERE id = ?", String.class,
                UUID.fromString(recibo));
        MvcResult r = tesorero.hacerConCsrf(json(post(BASE + "/recibos/" + recibo + "/cobros"),
                cuerpo.replaceFirst("\\}$", ", \"version\": " + version + "}")));
        assertThat(estado(r)).as(cuerpo(r)).isIn(200, 201);
    }

    private String crearHermano(String nombre) throws Exception {
        MvcResult r = tesorero.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba", "fechaAlta": "2020-01-10"}""".formatted(nombre)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
    }

    private String proveedor(String nombre) throws Exception {
        MvcResult r = tesorero.hacerConCsrf(json(post(BASE + "/proveedores"), "{\"nombre\": \"" + nombre + "\"}"));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
    }

    private MvcResult crearFactura(String proveedor, String numero, String emision, String vencimiento, String importe)
            throws Exception {
        String datos = """
                {"proveedorId": "%s", "numero": "%s", "fechaEmision": "%s", "fechaVencimiento": %s,
                 "concepto": "Concepto %s", "categoriaId": "%s", "importe": %s}"""
                .formatted(proveedor, numero, emision, vencimiento == null ? "null" : "\"" + vencimiento + "\"", numero,
                        categoria("Flores y cera"), importe);
        MockMultipartHttpServletRequestBuilder peticion = multipart(BASE + "/facturas");
        peticion.file(new MockMultipartFile("datos", "", MediaType.APPLICATION_JSON_VALUE,
                datos.getBytes(StandardCharsets.UTF_8)));
        return tesorero.hacerConCsrf(peticion);
    }

    private static BigDecimal importe(String json, String ruta) {
        Object valor = JsonPath.read(json, ruta);
        if (valor instanceof List<?> lista) {
            valor = lista.get(0);
        }
        return new BigDecimal(valor.toString());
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
