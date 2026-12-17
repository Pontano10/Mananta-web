package es.mananta.tesoreria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;
import es.mananta.comun.cifrado.Cifrador;
import es.mananta.comun.sepa.CalendarioTarget;
import es.mananta.tesoreria.Pain002.Tx;

/** Devoluciones: fichero pain.002, marcado a mano, gastos y nuevo intento de cobro (S31). Datos ficticios. */
class DevolucionesIT extends PruebaAccesoCruzado {

    private static final String REMESAS = "/api/tesoreria/remesas";
    private static final String DEVOLUCIONES = "/api/tesoreria/devoluciones";
    private static final String HERMANOS = "/api/censo/hermanos";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final int EJERCICIO = LocalDate.now(MADRID).getYear();
    private static final String FECHA_CARGO = EJERCICIO + "-01-15";
    private static final String IBAN_ENTIDAD = "ES9121000418450200051332";
    private static final String IBAN_PADRE = "ES7921000813610123456789";
    private static final String IBAN_OTRO = "ES1000492352082414205416";

    @Autowired
    private Cifrador cifrador;

    private Navegador tesorero;
    private Navegador tesoreroB;
    private String fechaCobro;

    @BeforeEach
    void preparar() throws Exception {
        AUTH.olvidarFallos();
        tesorero = personaCon(entidadA, "TESORERIA:EDITAR", "CENSO:EDITAR");
        tesoreroB = personaCon(entidadB, "TESORERIA:EDITAR", "CENSO:EDITAR");
        acreedor(entidadA, "ES23000G12345678");
        fechaCobro = CalendarioTarget.sumarHabiles(LocalDate.now(MADRID), 3).toString();
    }

    // --- Importación ------------------------------------------------------------------------------

    @Test
    void importarDevuelveLosRecibosConGastosYElMismoFicheroDosVecesNoCambiaNada() throws Exception {
        Escenario e = remesaCargada("FICHERO_SEPA");
        byte[] fichero = Pain002.fichero(Pain002.V03, e.msgId, "PART",
                new Tx(e.e2ePadre, "RJCT", "AM04", "30.00"),
                new Tx(e.e2eOtro, "ACCP", null, "10.00"),
                new Tx("REM-INVENTADA-00009", "RJCT", "MS02", "1.00"));

        MvcResult analisis = analizar(tesorero, fichero);
        assertThat(estado(analisis)).as(cuerpo(analisis)).isEqualTo(200);
        String a = cuerpo(analisis);
        assertThat((String) JsonPath.read(a, "$.formato")).isEqualTo("pain.002.001.03");
        assertThat((Object) JsonPath.read(a, "$.importadoEl")).isNull();
        assertThat((List<String>) JsonPath.read(a, "$.devoluciones[*].titular")).containsExactly("Padre Prueba");
        assertThat((Integer) JsonPath.read(a, "$.devoluciones[0].recibos")).isEqualTo(3);
        assertThat((String) JsonPath.read(a, "$.devoluciones[0].motivo")).isEqualTo("AM04");
        assertThat((Boolean) JsonPath.read(a, "$.devoluciones[0].revisarCuenta")).isFalse();
        assertThat((List<String>) JsonPath.read(a, "$.incidencias[*].tipo")).containsExactly("NO_ENCONTRADO");
        assertThat((Integer) JsonPath.read(a, "$.otras")).isEqualTo(1);
        assertThat(new BigDecimal(JsonPath.read(a, "$.total").toString())).isEqualByComparingTo("30.00");
        assertThat(a).doesNotContain(IBAN_PADRE);
        String huella = JsonPath.read(a, "$.huella");
        // Analizar no cambia nada.
        assertThat(contar("SELECT count(*) FROM recibo WHERE entidad_id = ? AND estado = 'DEVUELTO'")).isZero();

        MvcResult aplicado = aplicar(tesorero, fichero, huella, "30.00", "2.50");
        assertThat(estado(aplicado)).as(cuerpo(aplicado)).isEqualTo(201);
        assertThat((Integer) JsonPath.read(cuerpo(aplicado), "$.devoluciones")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(cuerpo(aplicado), "$.recibos")).isEqualTo(3);
        assertThat((Integer) JsonPath.read(cuerpo(aplicado), "$.recibosGastos")).isEqualTo(1);

        for (String h : List.of(e.padre, e.hija, e.hijo)) {
            String recibo = reciboDe(h);
            assertThat(fila(recibo, "estado")).isEqualTo("DEVUELTO");
            assertThat(fila(recibo, "importe_cobrado")).isEqualTo("0.00");
            assertThat(fila(recibo, "remesa_id")).isNull();
            assertThat(jdbc.queryForObject("SELECT motivo_anulacion FROM cobro WHERE recibo_id = ? AND anulado IS NOT NULL",
                    String.class, UUID.fromString(recibo))).contains("AM04").contains("REM-");
        }
        assertThat(fila(reciboDe(e.otro), "estado")).isEqualTo("COBRADO");
        assertThat(jdbc.queryForObject("""
                SELECT tipo || ':' || importe || ':' || estado || ':' || forma_pago FROM recibo
                 WHERE pagador_id = ? AND tipo = 'GASTOS_DEVOLUCION'""", String.class, UUID.fromString(e.padre)))
                .isEqualTo("GASTOS_DEVOLUCION:2.50:PENDIENTE:DOMICILIACION");
        MvcResult detalle = tesorero.hacer(get(REMESAS + "/" + e.remesa));
        assertThat((Integer) JsonPath.read(cuerpo(detalle), "$.devueltos")).isEqualTo(1);
        assertThat(new BigDecimal(JsonPath.read(cuerpo(detalle), "$.importeDevuelto").toString())).isEqualByComparingTo("30.00");
        assertThat((String) JsonPath.read(cuerpo(detalle), "$.lista[0].devolucion.motivo")).isEqualTo("AM04");
        assertThat((String) JsonPath.read(cuerpo(detalle), "$.lista[0].devolucion.origen")).isEqualTo("IMPORTACION");
        assertThat((Object) JsonPath.read(cuerpo(detalle), "$.lista[1].devolucion")).isNull();
        MvcResult listado = tesorero.hacer(get("/api/tesoreria/recibos").param("estado", "DEVUELTO"));
        assertThat((List<String>) JsonPath.read(cuerpo(listado), "$.elementos[*].motivoDevolucion"))
                .containsOnly("AM04").hasSize(3);

        // Segunda vez: no cambia nada.
        String antes = foto();
        MvcResult otraVez = aplicar(tesorero, fichero, huella, "30.00", "2.50");
        assertThat(estado(otraVez)).isEqualTo(409);
        assertThat(error(otraVez)).isEqualTo("fichero_ya_importado");
        assertThat(foto()).isEqualTo(antes);
        assertThat((Object) JsonPath.read(cuerpo(analizar(tesorero, fichero)), "$.importadoEl")).isNotNull();
        // Otro fichero que repite el cargo ya devuelto: incidencia y nada más.
        byte[] otro = Pain002.fichero(Pain002.V10, e.msgId, null, new Tx(e.e2ePadre, "RJCT", "MD06", "30.00"));
        String o = cuerpo(analizar(tesorero, otro));
        assertThat((List<String>) JsonPath.read(o, "$.incidencias[*].tipo")).containsExactly("YA_DEVUELTO");
        assertThat((List<Object>) JsonPath.read(o, "$.devoluciones")).isEmpty();

        MvcResult historial = tesorero.hacer(get(DEVOLUCIONES));
        assertThat((Integer) JsonPath.read(cuerpo(historial), "$.total")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(cuerpo(historial), "$.elementos[0].incidencias")).isEqualTo(1);
        assertThat(contar("SELECT count(*) FROM auditoria WHERE entidad_id = ? AND accion = 'devolucion.importar'"))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT detalle::text FROM auditoria WHERE entidad_id = ? AND accion = 'devolucion.importar'",
                String.class, entidadA)).doesNotContain("Padre").doesNotContain("ES79");
    }

    @Test
    void incidenciasDeImporteRemesaNoCargadaYRechazoTotal() throws Exception {
        Escenario e = remesaGenerada("FICHERO_SEPA");
        // Un rechazo antes del cargo (remesa aún generada) se puede aplicar: ya no es una incidencia.
        String noCargada = cuerpo(analizar(tesorero, Pain002.fichero(Pain002.V03, e.msgId, null,
                new Tx(e.e2ePadre, "RJCT", "AC04", "30.00"))));
        assertThat((List<Object>) JsonPath.read(noCargada, "$.incidencias")).isEmpty();
        assertThat((List<String>) JsonPath.read(noCargada, "$.devoluciones[*].endToEndId")).containsExactly(e.e2ePadre);
        // Rechazo del fichero entero: todos los cargos con el motivo del grupo.
        String total = cuerpo(analizar(tesorero, Pain002.fichero(Pain002.V03, e.msgId, "RJCT")));
        assertThat((List<Object>) JsonPath.read(total, "$.incidencias")).isEmpty();
        assertThat((List<String>) JsonPath.read(total, "$.devoluciones[*].endToEndId"))
                .containsExactlyInAnyOrder(e.e2ePadre, e.e2eOtro);
        // De una remesa que no es nuestra, sigue siendo una incidencia.
        String ajena = cuerpo(analizar(tesorero, Pain002.fichero(Pain002.V03, "OTRA-REMESA", "RJCT")));
        assertThat((List<String>) JsonPath.read(ajena, "$.incidencias[*].tipo")).containsExactly("REMESA_RECHAZADA");

        cargar(e.remesa);
        String importe = cuerpo(analizar(tesorero, Pain002.fichero(Pain002.V03, e.msgId, null,
                new Tx(e.e2ePadre, "RJCT", "AC04", "29.99"), new Tx(e.e2eOtro, "RJCT", "AC04", null),
                new Tx(e.e2eOtro, "RJCT", "AC04", null))));
        assertThat((List<String>) JsonPath.read(importe, "$.incidencias[*].tipo"))
                .containsExactly("IMPORTE_DISTINTO", "REPETIDA");
        assertThat((Boolean) JsonPath.read(importe, "$.devoluciones[0].revisarCuenta")).isTrue();

        MvcResult formato = analizar(tesorero, "<Document xmlns=\"urn:iso:std:iso:20022:tech:xsd:camt.054.001.08\"/>"
                .getBytes());
        assertThat(estado(formato)).isEqualTo(422);
        assertThat(error(formato)).isEqualTo("formato_no_admitido");
        // Si el total cambió desde la vista previa, no se aplica nada.
        byte[] f = Pain002.fichero(Pain002.V03, e.msgId, null, new Tx(e.e2eOtro, "RJCT", "AM04", "10.00"));
        String h = JsonPath.read(cuerpo(analizar(tesorero, f)), "$.huella");
        assertThat(error(aplicar(tesorero, f, h, "99.00", null))).isEqualTo("devoluciones_cambiadas");
        assertThat(error(aplicar(tesorero, f, "0".repeat(64), "10.00", null))).isEqualTo("fichero_distinto");
        assertThat(contar("SELECT count(*) FROM devolucion_importacion WHERE entidad_id = ?")).isZero();
    }

    @Test
    void dosAplicacionesALaVezSoloDevuelvenUnaVez() throws Exception {
        Escenario e = remesaCargada("FICHERO_SEPA");
        byte[] fichero = Pain002.fichero(Pain002.V10, e.msgId, null, new Tx(e.e2eOtro, "RJCT", "AM04", "10.00"));
        String huella = JsonPath.read(cuerpo(analizar(tesorero, fichero)), "$.huella");
        ExecutorService hilos = Executors.newFixedThreadPool(3);
        int aplicadas = 0;
        try {
            Callable<MvcResult> tarea = () -> aplicar(tesorero, fichero, huella, "10.00", "1.00");
            for (Future<MvcResult> f : hilos.invokeAll(List.of(tarea, tarea, tarea))) {
                int s = estado(f.get());
                assertThat(s).isIn(201, 409);
                aplicadas += s == 201 ? 1 : 0;
            }
        } finally {
            hilos.shutdown();
        }
        assertThat(aplicadas).isEqualTo(1);
        assertThat(contar("SELECT count(*) FROM recibo WHERE entidad_id = ? AND tipo = 'GASTOS_DEVOLUCION'")).isEqualTo(1);
        assertThat(contar("SELECT devueltos FROM remesa WHERE entidad_id = ?")).isEqualTo(1);
    }

    // --- Nuevo intento ----------------------------------------------------------------------------

    @Test
    void unDevueltoNoSeRemesaSoloYVolverARemesarLoProponeConRcur() throws Exception {
        Escenario e = remesaCargada("FICHERO_SEPA");
        marcar(e.remesa, adeudo(e.remesa, e.padre), "{\"motivo\": \"AM04\", \"gastos\": 3}");
        emitir("Lotería", "4.00", e.otro);

        String previa = cuerpo(vistaPrevia());
        assertThat((List<String>) JsonPath.read(previa, "$.adeudos[*].titular")).containsExactly("Otro Prueba");
        assertThat((List<String>) JsonPath.read(previa, "$.excluidos[*].motivo")).containsExactly("RECIBOS_DEVUELTOS");
        assertThat((Integer) JsonPath.read(previa, "$.excluidos[0].recibos")).isEqualTo(1); // los gastos esperan

        List<String> devueltos = List.of(reciboDe(e.padre), reciboDe(e.hija), reciboDe(e.hijo));
        MvcResult vuelve = volver(tesorero, devueltos, false);
        assertThat(estado(vuelve)).as(cuerpo(vuelve)).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(vuelve), "$.recibos")).isEqualTo(3);
        devueltos.forEach(r -> assertThat(fila(r, "estado")).isEqualTo("PENDIENTE"));
        assertThat(error(volver(tesorero, devueltos, false))).isEqualTo("recibo_no_devuelto");

        String otra = cuerpo(vistaPrevia());
        assertThat((List<String>) JsonPath.read(otra, "$.adeudos[*].titular")).containsExactly("Padre Prueba", "Otro Prueba");
        assertThat((List<String>) JsonPath.read(otra, "$.adeudos[*].secuencia")).containsOnly("RCUR");
        assertThat((Integer) JsonPath.read(otra, "$.adeudos[0].recibos.length()")).isEqualTo(4);
        assertThat(new BigDecimal(JsonPath.read(otra, "$.adeudos[0].importe").toString())).isEqualByComparingTo("33.00");
    }

    @Test
    void cuentaInvalidaPideConfirmacionYUnDevueltoSeCobraEnVentanilla() throws Exception {
        Escenario e = remesaCargada("FICHERO_SEPA");
        marcar(e.remesa, adeudo(e.remesa, e.padre), "{\"motivo\": \"AC04\"}");
        String recibo = reciboDe(e.padre);
        MvcResult sinConfirmar = volver(tesorero, List.of(recibo), false);
        assertThat(estado(sinConfirmar)).isEqualTo(422);
        assertThat(error(sinConfirmar)).isEqualTo("confirmacion_requerida");
        assertThat(fila(recibo, "estado")).isEqualTo("DEVUELTO");
        assertThat(estado(volver(tesorero, List.of(recibo), true))).isEqualTo(200);
        assertThat(fila(recibo, "estado")).isEqualTo("PENDIENTE");

        String hija = reciboDe(e.hija);
        MvcResult cobro = tesorero.hacerConCsrf(json(post("/api/tesoreria/recibos/" + hija + "/cobros"),
                "{\"medio\": \"EFECTIVO\", \"importe\": 4, \"version\": " + fila(hija, "version") + "}"));
        assertThat(estado(cobro)).as(cuerpo(cobro)).isEqualTo(200);
        assertThat(fila(hija, "estado")).isEqualTo("PARCIAL");
        // Anular un devuelto también se puede (su cobro por domiciliación ya está anulado).
        String hijo = reciboDe(e.hijo);
        MvcResult anulado = tesorero.hacerConCsrf(json(post("/api/tesoreria/recibos/" + hijo + "/anulacion"),
                "{\"motivo\": \"No se cobrará\", \"version\": " + fila(hijo, "version") + "}"));
        assertThat(estado(anulado)).as(cuerpo(anulado)).isEqualTo(200);
        assertThat(fila(hijo, "estado")).isEqualTo("ANULADO");
    }

    // --- Estabilización E6: no cobrar dos veces ----------------------------------------------------

    @Test
    void unCobroDomiciliadoNoSeAnulaAManoYUnDevueltoCobradoEnVentanillaVuelveADevuelto() throws Exception {
        Escenario e = remesaCargada("FICHERO_SEPA");
        String hija = reciboDe(e.hija);
        String domiciliado = jdbc.queryForObject("SELECT id::text FROM cobro WHERE recibo_id = ?", String.class,
                UUID.fromString(hija));
        MvcResult aMano = tesorero.hacerConCsrf(json(post("/api/tesoreria/cobros/" + domiciliado + "/anulacion"),
                "{\"motivo\": \"El banco lo devolvió\"}"));
        assertThat(estado(aMano)).isEqualTo(409);
        assertThat(error(aMano)).isEqualTo("cobro_domiciliado");
        assertThat(fila(hija, "estado")).isEqualTo("COBRADO");

        marcar(e.remesa, adeudo(e.remesa, e.padre), "{\"motivo\": \"AM04\"}");
        assertThat(fila(hija, "estado")).isEqualTo("DEVUELTO");
        MvcResult cobro = tesorero.hacerConCsrf(json(post("/api/tesoreria/recibos/" + hija + "/cobros"),
                "{\"medio\": \"EFECTIVO\", \"version\": " + fila(hija, "version") + "}"));
        assertThat(estado(cobro)).as(cuerpo(cobro)).isEqualTo(200);
        assertThat(fila(hija, "estado")).isEqualTo("COBRADO");
        String ventanilla = jdbc.queryForObject(
                "SELECT id::text FROM cobro WHERE recibo_id = ? AND medio = 'EFECTIVO'", String.class, UUID.fromString(hija));
        MvcResult anulado = tesorero.hacerConCsrf(json(post("/api/tesoreria/cobros/" + ventanilla + "/anulacion"),
                "{\"motivo\": \"Error\"}"));
        assertThat(estado(anulado)).as(cuerpo(anulado)).isEqualTo(200);
        // Vuelve a devuelto (no a pendiente): la remesa siguiente no lo carga sola.
        assertThat(fila(hija, "estado")).isEqualTo("DEVUELTO");
        // Al volver a remesarlo se resuelve la devolución.
        assertThat(estado(volver(tesorero, List.of(hija), false))).isEqualTo(200);
        assertThat(fila(hija, "estado")).isEqualTo("PENDIENTE");
        assertThat(fila(hija, "devuelto_desde")).isNull();
    }

    @Test
    void unRechazoAntesDelCargoNoCreaCobrosYElRechazoTotalDevuelveLoQueQueda() throws Exception {
        Escenario e = remesaGenerada("FICHERO_SEPA");
        byte[] fichero = Pain002.fichero(Pain002.V10, e.msgId, "PART", new Tx(e.e2ePadre, "RJCT", "AC04", "30.00"));
        String huella = JsonPath.read(cuerpo(analizar(tesorero, fichero)), "$.huella");
        MvcResult aplicado = aplicar(tesorero, fichero, huella, "30.00", "2.00");
        assertThat(estado(aplicado)).as(cuerpo(aplicado)).isEqualTo(201);
        String hija = reciboDe(e.hija);
        assertThat(fila(hija, "estado")).isEqualTo("DEVUELTO");
        assertThat(fila(hija, "remesa_id")).isNull();
        cargar(e.remesa);
        // Solo se cobra lo que no rechazó el banco.
        assertThat(fila(reciboDe(e.otro), "estado")).isEqualTo("COBRADO");
        assertThat(fila(hija, "estado")).isEqualTo("DEVUELTO");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cobro WHERE recibo_id = ?", Long.class,
                UUID.fromString(hija))).isZero();

        MvcResult rechazo = tesorero.hacerConCsrf(json(post(REMESAS + "/" + e.remesa + "/rechazo"),
                "{\"motivo\": \"MS03\"}"));
        assertThat(estado(rechazo)).as(cuerpo(rechazo)).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(rechazo), "$.devueltos")).isEqualTo(2);
        assertThat(fila(reciboDe(e.otro), "estado")).isEqualTo("DEVUELTO");
        assertThat(error(tesorero.hacerConCsrf(json(post(REMESAS + "/" + e.remesa + "/rechazo"),
                "{\"motivo\": \"MS03\"}")))).isEqualTo("remesa_con_devoluciones");
        assertThat(contar("SELECT count(*) FROM auditoria WHERE entidad_id = ? AND accion = 'remesa.rechazar'"))
                .isEqualTo(1);
    }

    @Test
    void sinDevolucionesNoSeAplicaNadaYLaFechaNoQuedaAntesDelCobro() throws Exception {
        Escenario e = remesaCargada("FICHERO_SEPA");
        byte[] aceptado = Pain002.fichero(Pain002.V03, e.msgId, "ACCP", new Tx(e.e2eOtro, "ACCP", null, "10.00"));
        String huella = JsonPath.read(cuerpo(analizar(tesorero, aceptado)), "$.huella");
        MvcResult nada = aplicar(tesorero, aceptado, huella, "0.00", null);
        assertThat(estado(nada)).isEqualTo(422);
        assertThat(error(nada)).isEqualTo("sin_devoluciones");
        assertThat(contar("SELECT count(*) FROM devolucion_importacion WHERE entidad_id = ?")).isZero();

        // El informe de prueba es de enero de 2026: la devolución nunca queda antes de la fecha de cobro.
        byte[] f = Pain002.fichero(Pain002.V03, e.msgId, null, new Tx(e.e2eOtro, "RJCT", "AM04", "10.00"));
        String h = JsonPath.read(cuerpo(analizar(tesorero, f)), "$.huella");
        assertThat(estado(aplicar(tesorero, f, h, "10.00", "1.00"))).isEqualTo(201);
        LocalDate fechaCobro = jdbc.queryForObject("SELECT fecha_cobro FROM remesa WHERE id = ?", LocalDate.class,
                UUID.fromString(e.remesa));
        assertThat(jdbc.queryForObject("SELECT fecha_devolucion FROM remesa_adeudo WHERE id = ?", LocalDate.class,
                UUID.fromString(adeudo(e.remesa, e.otro)))).isEqualTo(fechaCobro);
        // El recibo de gastos va en el ejercicio de la entidad (aquí empieza el 1 de enero).
        assertThat(jdbc.queryForObject("SELECT ejercicio FROM recibo WHERE entidad_id = ? AND tipo = 'GASTOS_DEVOLUCION'"
                + " AND hermano_id = ?", Integer.class, entidadA, UUID.fromString(e.otro))).isEqualTo(fechaCobro.getYear());
    }

    @Test
    void losGastosDeDevolucionVanAlEjercicioDeLaEntidad() throws Exception {
        // Ejercicio de septiembre a agosto: una devolución de marzo es del ejercicio que empezó en septiembre.
        Escenario e = remesaCargada("FICHERO_SEPA");
        LocalDate hoy = LocalDate.now(MADRID);
        int esperado = CalendarioCuotas.ejercicioDe(hoy, new es.mananta.entidad.api.InicioEjercicio(9, 1));
        jdbc.update("UPDATE entidad SET inicio_ejercicio_mes = 9, inicio_ejercicio_dia = 1 WHERE id = ?", entidadA);
        try {
            assertThat(estado(marcar(e.remesa, adeudo(e.remesa, e.otro),
                    "{\"motivo\": \"AM04\", \"gastos\": 1.5}"))).isEqualTo(200);
        } finally {
            jdbc.update("UPDATE entidad SET inicio_ejercicio_mes = 1, inicio_ejercicio_dia = 1 WHERE id = ?", entidadA);
        }
        assertThat(jdbc.queryForObject("SELECT ejercicio FROM recibo WHERE entidad_id = ? AND tipo = 'GASTOS_DEVOLUCION'"
                + " AND hermano_id = ?", Integer.class, entidadA, UUID.fromString(e.otro))).isEqualTo(esperado);
    }

    @Test
    void enElPortalElMotivoBancarioSoloLoVeElPagador() throws Exception {
        Escenario e = remesaCargada("FICHERO_SEPA");
        marcar(e.remesa, adeudo(e.remesa, e.padre), "{\"motivo\": \"AM04\"}");
        String hija = reciboDe(e.hija);
        Navegador laHija = hermanoCon(e.hija);
        String vistaHija = cuerpo(laHija.hacer(get("/api/portal/recibos/" + hija)));
        assertThat((String) JsonPath.read(vistaHija, "$.recibo.estado")).isEqualTo("DEVUELTO");
        assertThat((Object) JsonPath.read(vistaHija, "$.recibo.motivoDevolucion")).isNull();
        String vistaPadre = cuerpo(hermanoCon(e.padre).hacer(get("/api/portal/recibos/" + hija)));
        assertThat((String) JsonPath.read(vistaPadre, "$.recibo.motivoDevolucion")).isEqualTo("AM04");
    }

    // --- Marcado manual ---------------------------------------------------------------------------

    @Test
    void marcarAManoEnRemesaManualConValidaciones() throws Exception {
        Escenario e = remesaGenerada("MANUAL");
        String adeudo = adeudo(e.remesa, e.otro);
        cargar(e.remesa);

        assertThat(estado(marcar(e.remesa, adeudo, "{\"motivo\": \"ZZ99\"}"))).isEqualTo(422);
        assertThat(estado(marcar(e.remesa, adeudo, "{\"motivo\": \"MS02\", \"fecha\": \""
                + LocalDate.now(MADRID).plusDays(1) + "\"}"))).isEqualTo(422);
        assertThat(estado(marcar(e.remesa, adeudo, "{\"motivo\": \"MS02\", \"gastos\": 500}"))).isEqualTo(422);
        assertThat(estado(marcar(e.remesa, UUID.randomUUID().toString(), "{\"motivo\": \"MS02\"}"))).isEqualTo(404);

        MvcResult ok = marcar(e.remesa, adeudo, "{\"motivo\": \"MS02\"}");
        assertThat(estado(ok)).as(cuerpo(ok)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(ok), "$.lista[1].devolucion.origen")).isEqualTo("MANUAL");
        assertThat((Object) JsonPath.read(cuerpo(ok), "$.lista[1].devolucion.reciboGastosId")).isNull();
        assertThat(fila(reciboDe(e.otro), "estado")).isEqualTo("DEVUELTO");
        assertThat(error(marcar(e.remesa, adeudo, "{\"motivo\": \"MS02\"}"))).isEqualTo("adeudo_ya_devuelto");
        assertThat(contar("SELECT count(*) FROM recibo WHERE entidad_id = ? AND tipo = 'GASTOS_DEVOLUCION'")).isZero();
    }

    @Test
    void losGastosPorDefectoSeConfiguran() throws Exception {
        assertThat(new BigDecimal(JsonPath.read(cuerpo(tesorero.hacer(get(REMESAS + "/configuracion"))),
                "$.gastosDevolucion").toString())).isEqualByComparingTo("0");
        MvcResult cambio = tesorero.hacerConCsrf(json(put(REMESAS + "/configuracion"),
                "{\"formaEnvio\": \"FICHERO_SEPA\", \"gastosDevolucion\": 1.75}"));
        assertThat(estado(cambio)).as(cuerpo(cambio)).isEqualTo(200);
        // Sin gastos en la petición se conservan.
        tesorero.hacerConCsrf(json(put(REMESAS + "/configuracion"), "{\"formaEnvio\": \"MANUAL\"}"));
        assertThat(new BigDecimal(JsonPath.read(cuerpo(tesorero.hacer(get(REMESAS + "/configuracion"))),
                "$.gastosDevolucion").toString())).isEqualByComparingTo("1.75");
        assertThat(estado(tesorero.hacerConCsrf(json(put(REMESAS + "/configuracion"),
                "{\"formaEnvio\": \"MANUAL\", \"gastosDevolucion\": 101}")))).isEqualTo(422);
    }

    // --- Autorización y acceso cruzado -------------------------------------------------------------

    @Test
    void verConsultaPeroNoDevuelveYSinTesoreriaNada() throws Exception {
        Escenario e = remesaCargada("FICHERO_SEPA");
        byte[] fichero = Pain002.fichero(Pain002.V03, e.msgId, null, new Tx(e.e2eOtro, "RJCT", "AM04", "10.00"));
        Navegador lector = personaCon(entidadA, "TESORERIA:VER");
        assertThat(estado(lector.hacer(get(DEVOLUCIONES)))).isEqualTo(200);
        assertThat(estado(analizar(lector, fichero))).isEqualTo(403);
        assertThat(estado(aplicar(lector, fichero, "0".repeat(64), "10.00", null))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(post(REMESAS + "/" + e.remesa + "/adeudos/" + adeudo(e.remesa, e.otro)
                + "/devolucion"), "{\"motivo\": \"MS02\"}")))).isEqualTo(403);
        assertThat(estado(volver(lector, List.of(reciboDe(e.otro)), true))).isEqualTo(403);
        Navegador ajeno = personaCon(entidadA, "CENSO:VER");
        assertThat(estado(ajeno.hacer(get(DEVOLUCIONES)))).isEqualTo(403);
        assertThat(fila(reciboDe(e.otro), "estado")).isEqualTo("COBRADO");
    }

    @Test
    void otraEntidadNoDevuelveNadaDeLaPrimeraNiAdivinandoIdentificadores() throws Exception {
        Escenario e = remesaCargada("FICHERO_SEPA");
        byte[] fichero = Pain002.fichero(Pain002.V03, e.msgId, null, new Tx(e.e2ePadre, "RJCT", "AM04", "30.00"));
        String b = cuerpo(analizar(tesoreroB, fichero));
        assertThat((List<Object>) JsonPath.read(b, "$.devoluciones")).isEmpty();
        assertThat((List<String>) JsonPath.read(b, "$.incidencias[*].tipo")).containsExactly("NO_ENCONTRADO");
        MvcResult aplicadoB = aplicar(tesoreroB, fichero, JsonPath.read(b, "$.huella"), "0", "5");
        assertThat(estado(aplicadoB)).isEqualTo(422);
        assertThat(error(aplicadoB)).isEqualTo("sin_devoluciones");
        assertThat(fila(reciboDe(e.padre), "estado")).isEqualTo("COBRADO");
        // La huella es por entidad: A puede importar el mismo fichero.
        String a = cuerpo(analizar(tesorero, fichero));
        assertThat((Object) JsonPath.read(a, "$.importadoEl")).isNull();

        String adeudo = adeudo(e.remesa, e.padre);
        assertThat(estado(tesoreroB.hacerConCsrf(json(post(REMESAS + "/" + e.remesa + "/adeudos/" + adeudo + "/devolucion"),
                "{\"motivo\": \"MS02\"}")))).isEqualTo(404);
        marcar(e.remesa, adeudo, "{\"motivo\": \"AM04\"}");
        MvcResult robo = volver(tesoreroB, List.of(reciboDe(e.padre)), true);
        assertThat(estado(robo)).isEqualTo(422);
        assertThat(error(robo)).isEqualTo("recibo_no_encontrado");
        assertThat(fila(reciboDe(e.padre), "estado")).isEqualTo("DEVUELTO");
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroB.hacer(get(DEVOLUCIONES))), "$.total")).isZero();
        assertThat(estado(tesoreroB.hacerConCsrf(json(post(REMESAS + "/" + e.remesa + "/rechazo"),
                "{\"motivo\": \"MS03\"}")))).isEqualTo(404);
        assertThat(fila(reciboDe(e.otro), "estado")).isEqualTo("COBRADO");
    }

    @Test
    void laMigracionProtegeLosEstados() throws Exception {
        Escenario e = remesaCargada("FICHERO_SEPA");
        String recibo = reciboDe(e.otro);
        assertThatThrownBy(() -> jdbc.update("UPDATE recibo SET estado = 'DEVUELTO' WHERE id = ?", UUID.fromString(recibo)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE remesa_adeudo SET devuelto = now() WHERE remesa_id = ?",
                UUID.fromString(e.remesa))).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE remesa SET devueltos = 5 WHERE id = ?", UUID.fromString(e.remesa)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // --- Escenario --------------------------------------------------------------------------------

    /** Padre (pagador de Hija e Hijo, 3 × 10 €) y Otro (10 €), en una remesa de dos cargos. */
    private record Escenario(String remesa, String msgId, String padre, String hija, String hijo, String otro,
            String e2ePadre, String e2eOtro) {
    }

    private Escenario remesaGenerada(String forma) throws Exception {
        String padre = crear("Padre", IBAN_PADRE, null);
        String hija = crear("Hija", null, padre);
        String hijo = crear("Hijo", null, padre);
        String otro = crear("Otro", IBAN_OTRO, null);
        mandato(padre, "PADRE-1");
        mandato(otro, "OTRO-1");
        emitir("Cuota de salida", "10.00", padre, hija, hijo, otro);
        MvcResult r = tesorero.hacerConCsrf(json(post(REMESAS), """
                {"fechaCobro": "%s", "formaEnvio": "%s", "totalEsperado": 40.00, "pagadoresExcluidos": []}"""
                .formatted(fechaCobro, forma)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        String id = JsonPath.read(cuerpo(r), "$.id");
        String msgId = jdbc.queryForObject("SELECT msg_id FROM remesa WHERE id = ?", String.class, UUID.fromString(id));
        return new Escenario(id, msgId, padre, hija, hijo, otro, e2e(id, padre), e2e(id, otro));
    }

    private Escenario remesaCargada(String forma) throws Exception {
        Escenario e = remesaGenerada(forma);
        cargar(e.remesa);
        return e;
    }

    private void cargar(String remesa) throws Exception {
        jdbc.update("UPDATE remesa SET fecha_cobro = ? WHERE id = ?", LocalDate.now(MADRID).minusDays(1),
                UUID.fromString(remesa));
        MvcResult r = tesorero.hacerConCsrf(post(REMESAS + "/" + remesa + "/carga"));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
    }

    private String e2e(String remesa, String pagador) {
        return jdbc.queryForObject("SELECT end_to_end_id FROM remesa_adeudo WHERE remesa_id = ? AND pagador_id = ?",
                String.class, UUID.fromString(remesa), UUID.fromString(pagador));
    }

    private String adeudo(String remesa, String pagador) {
        return jdbc.queryForObject("SELECT id::text FROM remesa_adeudo WHERE remesa_id = ? AND pagador_id = ?",
                String.class, UUID.fromString(remesa), UUID.fromString(pagador));
    }

    /** Estados, importes y cobros de la entidad A, para comprobar que algo no cambió nada. */
    private String foto() {
        return jdbc.queryForObject("""
                SELECT (SELECT string_agg(id || estado || importe_cobrado || version, ',' ORDER BY id) FROM recibo
                         WHERE entidad_id = ?)
                    || (SELECT string_agg(id || coalesce(anulado::text, '-'), ',' ORDER BY id) FROM cobro WHERE entidad_id = ?)
                    || (SELECT string_agg(devueltos || ':' || importe_devuelto, ',') FROM remesa WHERE entidad_id = ?)""",
                String.class, entidadA, entidadA, entidadA);
    }

    // --- Auxiliares -------------------------------------------------------------------------------

    private MvcResult analizar(Navegador n, byte[] fichero) throws Exception {
        return n.hacerConCsrf(multipart(DEVOLUCIONES + "/analisis")
                .file(new MockMultipartFile("fichero", "devoluciones.xml", "application/xml", fichero)));
    }

    private MvcResult aplicar(Navegador n, byte[] fichero, String huella, String total, String gastos) throws Exception {
        var p = multipart(DEVOLUCIONES)
                .file(new MockMultipartFile("fichero", "devoluciones.xml", "application/xml", fichero))
                .param("huella", huella).param("totalEsperado", total);
        if (gastos != null) {
            p.param("gastos", gastos);
        }
        return n.hacerConCsrf(p);
    }

    /** Persona con perfil Hermano vinculada a la ficha (portal). */
    private Navegador hermanoCon(String hermanoId) throws Exception {
        Persona persona = Persona.nueva("Hermano " + hermanoId.substring(0, 8), "hermano");
        UUID usuario = datos.usuarioEn(persona, entidadA);
        datos.perfil(usuario, entidadA, "HERMANO");
        jdbc.update("UPDATE membresia SET hermano_id = ? WHERE usuario_id = ? AND entidad_id = ?",
                UUID.fromString(hermanoId), usuario, entidadA);
        return entrar(persona, entidadA);
    }

    private MvcResult marcar(String remesa, String adeudo, String cuerpo) throws Exception {
        return tesorero.hacerConCsrf(json(post(REMESAS + "/" + remesa + "/adeudos/" + adeudo + "/devolucion"), cuerpo));
    }

    private MvcResult volver(Navegador n, List<String> recibos, boolean confirmado) throws Exception {
        String lista = String.join("\", \"", recibos);
        return n.hacerConCsrf(json(post("/api/tesoreria/recibos/volver-a-remesar"),
                "{\"recibos\": [\"" + lista + "\"], \"confirmado\": " + confirmado + "}"));
    }

    private MvcResult vistaPrevia() throws Exception {
        return tesorero.hacerConCsrf(json(post(REMESAS + "/vista-previa"), "{\"fechaCobro\": \"" + fechaCobro + "\"}"));
    }

    private long contar(String sql) {
        return jdbc.queryForObject(sql, Long.class, entidadA);
    }

    private void acreedor(UUID entidad, String id) {
        jdbc.update("UPDATE entidad SET acreedor_sepa_id = ?, iban_cifrado = ? WHERE id = ?", id,
                cifrador.cifrar(IBAN_ENTIDAD), entidad);
    }

    private void emitir(String concepto, String importe, String... hermanos) throws Exception {
        String lista = String.join("\", \"", hermanos);
        MvcResult r = tesorero.hacerConCsrf(json(post("/api/tesoreria/extraordinarias"), """
                {"concepto": "%s", "importe": %s, "fechaCargo": "%s", "plazos": 1, "alcance": "HERMANOS",
                 "hermanos": ["%s"]}""".formatted(concepto, importe, FECHA_CARGO, lista)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        String cuota = JsonPath.read(cuerpo(r), "$.cuota.id");
        MvcResult e = tesorero.hacerConCsrf(post("/api/tesoreria/extraordinarias/" + cuota + "/emision"));
        assertThat(estado(e)).as(cuerpo(e)).isEqualTo(200);
    }

    private String reciboDe(String hermano) {
        return jdbc.queryForObject("""
                SELECT id::text FROM recibo WHERE hermano_id = ? AND tipo <> 'GASTOS_DEVOLUCION' ORDER BY numero LIMIT 1""",
                String.class, UUID.fromString(hermano));
    }

    private String fila(String recibo, String columna) {
        return jdbc.queryForObject("SELECT " + columna + "::text FROM recibo WHERE id = ?", String.class,
                UUID.fromString(recibo));
    }

    private String crear(String nombre, String iban, String pagador) throws Exception {
        String extra = (iban == null ? "" : ", \"iban\": \"" + iban + "\"")
                + (pagador == null ? "" : ", \"pagadorId\": \"" + pagador + "\"");
        MvcResult r = tesorero.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba", "fechaAlta": "2020-01-10"%s}""".formatted(nombre, extra)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
    }

    private String mandato(String hermano, String referencia) throws Exception {
        MvcResult r = tesorero.hacerConCsrf(json(post(HERMANOS + "/" + hermano + "/mandatos"),
                "{\"referencia\": \"" + referencia + "\", \"fechaFirma\": \"2024-01-10\"}"));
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
