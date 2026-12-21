package es.mananta.tesoreria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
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

import es.mananta.comun.sepa.GeneradorPain008;
import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;
import es.mananta.comun.cifrado.Cifrador;
import es.mananta.comun.sepa.CalendarioTarget;

/** Remesas SEPA: vista previa, generación, fichero, carga, anulación y envío manual (S30). Datos ficticios. */
class RemesasIT extends PruebaAccesoCruzado {

    private static final String BASE = "/api/tesoreria/remesas";
    private static final String HERMANOS = "/api/censo/hermanos";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final int EJERCICIO = LocalDate.now(MADRID).getYear();
    private static final String FECHA_CARGO = EJERCICIO + "-01-15";
    private static final String IBAN_ENTIDAD = "ES9121000418450200051332";
    private static final String IBAN_PADRE = "ES7921000813610123456789";
    private static final String IBAN_OTRO = "ES1000492352082414205416";
    private static final String IBAN_NUEVO = "ES7620770024003102575766";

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

    // --- Generación y fichero ---------------------------------------------------------------------

    @Test
    void agrupaPorPagadorExcluyeLoQueNoSePuedeCobrarYElFicheroValida() throws Exception {
        String padre = crear("Padre", IBAN_PADRE, null);
        String hija = crear("Hija", null, padre);
        String hijo = crear("Hijo", null, padre);
        String otro = crear("Otro", IBAN_OTRO, null);
        String cambia = crear("Cambia", IBAN_OTRO, null);
        String cancelado = crear("Cancelado", IBAN_OTRO, null);
        mandato(padre, "PADRE-1");
        mandato(otro, "OTRO-1");
        mandato(cambia, "CAMBIA-1");
        String mandatoCancelado = mandato(cancelado, "CANCELADO-1");
        emitir("Cuota de salida", "10.00", padre, hija, hijo, otro, cambia, cancelado);
        // Después de emitir: uno cambia de cuenta y a otro se le cancela el mandato.
        jdbc.update("UPDATE hermano SET iban = ? WHERE id = ?", cifrador.cifrar(IBAN_NUEVO), UUID.fromString(cambia));
        assertThat(estado(tesorero.hacerConCsrf(json(post(HERMANOS + "/" + cancelado + "/mandatos/" + mandatoCancelado
                + "/cancelacion"), "{\"motivo\": \"PETICION_DEUDOR\"}")))).isEqualTo(200);

        MvcResult previa = vistaPrevia(tesorero, fechaCobro);
        assertThat(estado(previa)).as(cuerpo(previa)).isEqualTo(200);
        String p = cuerpo(previa);
        assertThat((List<String>) JsonPath.read(p, "$.adeudos[*].titular")).containsExactly("Padre Prueba", "Otro Prueba");
        assertThat((Integer) JsonPath.read(p, "$.adeudos[0].recibos.length()")).isEqualTo(3);
        assertThat(new BigDecimal(JsonPath.read(p, "$.total").toString())).isEqualByComparingTo("40.00");
        assertThat((List<String>) JsonPath.read(p, "$.adeudos[*].secuencia")).containsOnly("FRST");
        assertThat((List<String>) JsonPath.read(p, "$.adeudos[*].ibanFinal")).containsExactly("6789", "5416");
        assertThat((List<String>) JsonPath.read(p, "$.excluidos[*].motivo"))
                .containsExactlyInAnyOrder("CUENTA_CAMBIADA", "SIN_MANDATO");
        assertThat(p).doesNotContain(IBAN_PADRE).doesNotContain(IBAN_OTRO);

        MvcResult generada = generar(tesorero, fechaCobro, "FICHERO_SEPA", "40.00", List.of());
        assertThat(estado(generada)).as(cuerpo(generada)).isEqualTo(201);
        String id = JsonPath.read(cuerpo(generada), "$.id");
        assertThat((String) JsonPath.read(cuerpo(generada), "$.referencia")).isEqualTo("REM-" + EJERCICIO + "-0001");
        assertThat((Integer) JsonPath.read(cuerpo(generada), "$.adeudos")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(cuerpo(generada), "$.recibos")).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recibo WHERE estado = 'REMESADO' AND remesa_id = ?",
                Long.class, UUID.fromString(id))).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT sum(importe) FROM recibo WHERE remesa_id = ?", BigDecimal.class,
                UUID.fromString(id))).isEqualByComparingTo("40.00");

        MvcResult xml = tesorero.hacer(get(BASE + "/" + id + "/xml"));
        assertThat(estado(xml)).isEqualTo(200);
        byte[] fichero = xml.getResponse().getContentAsByteArray();
        GeneradorPain008.validar(fichero);
        String texto = new String(fichero, StandardCharsets.UTF_8);
        assertThat(texto).contains("<NbOfTxs>2</NbOfTxs><CtrlSum>40.00</CtrlSum>")
                .contains("<IBAN>" + IBAN_PADRE + "</IBAN>").contains("<IBAN>" + IBAN_ENTIDAD + "</IBAN>")
                .contains("<MndtId>PADRE-1</MndtId>").contains("<InstdAmt Ccy=\"EUR\">30.00</InstdAmt>")
                .contains("<Id>ES23000G12345678</Id>").doesNotContain("CAMBIA-1");
        assertThat(xml.getResponse().getHeader("Content-Disposition")).contains("remesa-REM-" + EJERCICIO + "-0001.xml");
        // La segunda descarga es el mismo fichero byte a byte.
        assertThat(tesorero.hacer(get(BASE + "/" + id + "/xml")).getResponse().getContentAsByteArray()).isEqualTo(fichero);
        // En la base de datos no hay ningún IBAN en claro.
        String guardado = jdbc.queryForObject("""
                SELECT r.xml_cifrado || string_agg(a.iban_cifrado, '') FROM remesa r JOIN remesa_adeudo a ON a.remesa_id = r.id
                 WHERE r.id = ? GROUP BY r.xml_cifrado""", String.class, UUID.fromString(id));
        assertThat(guardado).doesNotContain(IBAN_PADRE).doesNotContain("2100");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE accion = 'remesa.descargar' AND entidad_id = ?",
                Long.class, entidadA)).isEqualTo(2);

        // Los recibos remesados no se pueden volver a remesar.
        MvcResult otra = vistaPrevia(tesorero, fechaCobro);
        assertThat((List<String>) JsonPath.read(cuerpo(otra), "$.adeudos")).isEmpty();
    }

    @Test
    void siLosRecibosCambianDesdeLaVistaPreviaNoSeGeneraYExcluirPagadoresFunciona() throws Exception {
        String uno = crear("Uno", IBAN_PADRE, null);
        String dos = crear("Dos", IBAN_OTRO, null);
        mandato(uno, "UNO-1");
        mandato(dos, "DOS-1");
        emitir("Cena", "12.50", uno, dos);

        MvcResult cambiado = generar(tesorero, fechaCobro, "FICHERO_SEPA", "12.50", List.of());
        assertThat(estado(cambiado)).isEqualTo(409);
        assertThat(error(cambiado)).isEqualTo("recibos_cambiados");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM remesa WHERE entidad_id = ?", Long.class, entidadA)).isZero();

        MvcResult sinDos = generar(tesorero, fechaCobro, "FICHERO_SEPA", "12.50", List.of(dos));
        assertThat(estado(sinDos)).as(cuerpo(sinDos)).isEqualTo(201);
        assertThat((List<String>) JsonPath.read(cuerpo(sinDos), "$.lista[*].titular")).containsExactly("Uno Prueba");
        assertThat(fila(reciboDe(dos), "estado")).isEqualTo("PENDIENTE");
    }

    @Test
    void dosGeneracionesALaVezSoloCreanUnaRemesa() throws Exception {
        String uno = crear("Uno", IBAN_PADRE, null);
        mandato(uno, "UNO-1");
        emitir("Cena", "20.00", uno);
        ExecutorService hilos = Executors.newFixedThreadPool(3);
        int creadas = 0;
        try {
            Callable<MvcResult> tarea = () -> generar(tesorero, fechaCobro, "FICHERO_SEPA", "20.00", List.of());
            for (Future<MvcResult> f : hilos.invokeAll(List.of(tarea, tarea, tarea))) {
                int e = estado(f.get());
                assertThat(e).isIn(201, 409, 422);
                creadas += e == 201 ? 1 : 0;
            }
        } finally {
            hilos.shutdown();
        }
        assertThat(creadas).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM remesa WHERE entidad_id = ?", Long.class, entidadA)).isEqualTo(1);
    }

    // --- Carga, anulación y secuencia --------------------------------------------------------------

    @Test
    void cargarDejaLosRecibosCobradosYElSiguienteAdeudoEsRcur() throws Exception {
        String uno = crear("Uno", IBAN_PADRE, null);
        mandato(uno, "UNO-1");
        emitir("Cena", "20.00", uno);
        String id = JsonPath.read(cuerpo(generar(tesorero, fechaCobro, "FICHERO_SEPA", "20.00", List.of())), "$.id");
        String recibo = reciboDe(uno);

        MvcResult pronto = tesorero.hacerConCsrf(post(BASE + "/" + id + "/carga"));
        assertThat(estado(pronto)).isEqualTo(422);
        assertThat(error(pronto)).isEqualTo("antes_de_fecha_cobro");

        jdbc.update("UPDATE remesa SET fecha_cobro = ? WHERE id = ?", LocalDate.now(MADRID).minusDays(1), UUID.fromString(id));
        MvcResult cargada = tesorero.hacerConCsrf(post(BASE + "/" + id + "/carga"));
        assertThat(estado(cargada)).as(cuerpo(cargada)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(cargada), "$.estado")).isEqualTo("CARGADA");
        assertThat(fila(recibo, "estado")).isEqualTo("COBRADO");
        assertThat(jdbc.queryForObject("SELECT medio || ':' || importe FROM cobro WHERE recibo_id = ?", String.class,
                UUID.fromString(recibo))).isEqualTo("DOMICILIACION:20.00");
        assertThat(jdbc.queryForObject("SELECT fecha_ultimo_cobro FROM mandato_sepa WHERE hermano_id = ?",
                LocalDate.class, UUID.fromString(uno))).isEqualTo(LocalDate.now(MADRID).minusDays(1));
        assertThat(error(tesorero.hacerConCsrf(post(BASE + "/" + id + "/carga")))).isEqualTo("remesa_no_generada");
        assertThat(error(anular(tesorero, id))).isEqualTo("remesa_no_generada");

        emitir("Segunda", "5.00", uno);
        assertThat((List<String>) JsonPath.read(cuerpo(vistaPrevia(tesorero, fechaCobro)), "$.adeudos[*].secuencia"))
                .containsExactly("RCUR");
    }

    @Test
    void unReciboRemesadoNoSeCobraNiAnulaYAnularLaRemesaLoDevuelveAPendienteConFrst() throws Exception {
        String uno = crear("Uno", IBAN_PADRE, null);
        mandato(uno, "UNO-1");
        emitir("Cena", "20.00", uno);
        String id = JsonPath.read(cuerpo(generar(tesorero, fechaCobro, "FICHERO_SEPA", "20.00", List.of())), "$.id");
        String recibo = reciboDe(uno);
        // Mientras está generada, un segundo adeudo del mismo mandato ya sería RCUR.
        emitir("Otra", "3.00", uno);
        assertThat((List<String>) JsonPath.read(cuerpo(vistaPrevia(tesorero, fechaCobro)), "$.adeudos[*].secuencia"))
                .containsExactly("RCUR");

        MvcResult cobro = tesorero.hacerConCsrf(json(post("/api/tesoreria/recibos/" + recibo + "/cobros"),
                "{\"medio\": \"EFECTIVO\", \"version\": " + fila(recibo, "version") + "}"));
        assertThat(estado(cobro)).isEqualTo(409);
        assertThat(error(cobro)).isEqualTo("recibo_en_remesa");
        MvcResult anularRecibo = tesorero.hacerConCsrf(json(post("/api/tesoreria/recibos/" + recibo + "/anulacion"),
                "{\"motivo\": \"x\", \"version\": " + fila(recibo, "version") + "}"));
        assertThat(error(anularRecibo)).isEqualTo("recibo_en_remesa");

        assertThat(estado(tesorero.hacerConCsrf(json(post(BASE + "/" + id + "/anulacion"), "{}")))).isEqualTo(422);
        MvcResult anulada = anular(tesorero, id);
        assertThat(estado(anulada)).as(cuerpo(anulada)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(anulada), "$.motivoAnulacion")).isEqualTo("El banco rechazó el fichero");
        assertThat(fila(recibo, "estado")).isEqualTo("PENDIENTE");
        assertThat(fila(recibo, "remesa_id")).isNull();
        // La remesa anulada no cuenta: vuelve a ser el primer adeudo del mandato.
        assertThat((List<String>) JsonPath.read(cuerpo(vistaPrevia(tesorero, fechaCobro)), "$.adeudos[*].secuencia"))
                .containsExactly("FRST");
        // El detalle conserva qué recibos llevaba.
        assertThat((Integer) JsonPath.read(cuerpo(tesorero.hacer(get(BASE + "/" + id))), "$.lista[0].recibos.length()"))
                .isEqualTo(1);
    }

    // --- Estabilización E6 ------------------------------------------------------------------------

    @Test
    void anularUnaRemesaYaDescargadaExigeConfirmarQueElBancoNoLaCobro() throws Exception {
        String uno = crear("Uno", IBAN_PADRE, null);
        mandato(uno, "UNO-D");
        emitir("Cena", "20.00", uno);
        String id = JsonPath.read(cuerpo(generar(tesorero, fechaCobro, "FICHERO_SEPA", "20.00", List.of())), "$.id");
        assertThat(estado(tesorero.hacer(get(BASE + "/" + id + "/xml")))).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT descargada IS NOT NULL FROM remesa WHERE id = ?", Boolean.class,
                UUID.fromString(id))).isTrue();

        MvcResult sinConfirmar = anular(tesorero, id);
        assertThat(estado(sinConfirmar)).isEqualTo(409);
        assertThat(error(sinConfirmar)).isEqualTo("remesa_descargada");
        assertThat(fila(reciboDe(uno), "estado")).isEqualTo("REMESADO");

        MvcResult confirmada = tesorero.hacerConCsrf(json(post(BASE + "/" + id + "/anulacion"),
                "{\"motivo\": \"El banco no la procesó\", \"confirmado\": true}"));
        assertThat(estado(confirmada)).as(cuerpo(confirmada)).isEqualTo(200);
        assertThat(fila(reciboDe(uno), "estado")).isEqualTo("PENDIENTE");
        // El recibo pasó por una remesa: retirar la cuota ya no lo borra (antes daba un error 500).
        String cuota = jdbc.queryForObject("SELECT cuota_extraordinaria_id::text FROM recibo WHERE id = ?", String.class,
                UUID.fromString(reciboDe(uno)));
        MvcResult retirar = tesorero.hacerConCsrf(delete("/api/tesoreria/extraordinarias/" + cuota + "/emision"));
        assertThat(estado(retirar)).as(cuerpo(retirar)).isEqualTo(409);
        assertThat(error(retirar)).isEqualTo("recibos_con_movimientos");
    }

    @Test
    void anularUnaRemesaConLaFechaDeCobroAlcanzadaTambienPideConfirmacion() throws Exception {
        String uno = crear("Uno", IBAN_PADRE, null);
        mandato(uno, "UNO-F");
        emitir("Cena", "20.00", uno);
        String id = JsonPath.read(cuerpo(generar(tesorero, fechaCobro, "MANUAL", "20.00", List.of())), "$.id");
        jdbc.update("UPDATE remesa SET fecha_cobro = ? WHERE id = ?", LocalDate.now(MADRID), UUID.fromString(id));
        assertThat(error(anular(tesorero, id))).isEqualTo("remesa_descargada");
    }

    @Test
    void unMandatoQueCaducaAntesDelCobroYUnNombreSinCaracteresSepaQuedanFuera() throws Exception {
        String caduca = crear("Caduca", IBAN_PADRE, null);
        String mandatoId = mandato(caduca, "CADUCA-1");
        jdbc.update("UPDATE mandato_sepa SET fecha_firma = ? WHERE id = ?",
                LocalDate.parse(fechaCobro).minusMonths(36), UUID.fromString(mandatoId));
        String raro = crear("Raro", IBAN_OTRO, null);
        mandato(raro, "RARO-1");
        jdbc.update("UPDATE hermano SET nombre = 'Ж', apellido1 = 'Ж', apellido2 = NULL WHERE id = ?",
                UUID.fromString(raro));
        emitir("Cena", "20.00", caduca, raro);
        MvcResult vista = vistaPrevia(tesorero, fechaCobro);
        assertThat(estado(vista)).as(cuerpo(vista)).isEqualTo(200);
        assertThat((List<String>) JsonPath.read(cuerpo(vista), "$.excluidos[*].motivo"))
                .containsExactlyInAnyOrder("MANDATO_CADUCADO", "NOMBRE_INVALIDO");
        assertThat((List<Object>) JsonPath.read(cuerpo(vista), "$.adeudos")).isEmpty();
    }

    // --- Envío manual y configuración -------------------------------------------------------------

    @Test
    void elEnvioManualNoTieneFicheroPeroSiRelacionEnExcelYPdf() throws Exception {
        MvcResult conf = tesorero.hacer(get(BASE + "/configuracion"));
        assertThat((String) JsonPath.read(cuerpo(conf), "$.formaEnvio")).isEqualTo("FICHERO_SEPA");
        assertThat((Boolean) JsonPath.read(cuerpo(conf), "$.acreedorCompleto")).isTrue();
        assertThat(estado(tesorero.hacerConCsrf(json(put(BASE + "/configuracion"), "{\"formaEnvio\": \"MANUAL\"}"))))
                .isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(tesorero.hacer(get(BASE + "/configuracion"))), "$.formaEnvio"))
                .isEqualTo("MANUAL");

        String uno = crear("Uno", IBAN_PADRE, null);
        mandato(uno, "UNO-1");
        emitir("Cena", "20.00", uno);
        MvcResult generada = generar(tesorero, fechaCobro, "MANUAL", "20.00", List.of());
        assertThat(estado(generada)).as(cuerpo(generada)).isEqualTo(201);
        String id = JsonPath.read(cuerpo(generada), "$.id");
        assertThat(jdbc.queryForObject("SELECT xml_cifrado FROM remesa WHERE id = ?", String.class, UUID.fromString(id)))
                .isNull();

        MvcResult xml = tesorero.hacer(get(BASE + "/" + id + "/xml"));
        assertThat(estado(xml)).isEqualTo(409);
        assertThat(error(xml)).isEqualTo("remesa_manual");
        MvcResult excel = tesorero.hacer(get(BASE + "/" + id + "/relacion").param("formato", "XLSX"));
        assertThat(estado(excel)).isEqualTo(200);
        assertThat(excel.getResponse().getContentAsByteArray()).startsWith(0x50, 0x4B);
        MvcResult pdf = tesorero.hacer(get(BASE + "/" + id + "/relacion").param("formato", "PDF"));
        assertThat(estado(pdf)).isEqualTo(200);
        assertThat(new String(pdf.getResponse().getContentAsByteArray(), 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        assertThat(DescargasRemesaService.ibanAgrupado(IBAN_PADRE)).isEqualTo("ES79 2100 0813 6101 2345 6789");
    }

    // --- Validaciones -----------------------------------------------------------------------------

    @Test
    void fechaDeCobroYDatosDelAcreedor() throws Exception {
        String uno = crear("Uno", IBAN_PADRE, null);
        mandato(uno, "UNO-1");
        emitir("Cena", "20.00", uno);
        LocalDate hoy = LocalDate.now(MADRID);
        assertThat(error(vistaPrevia(tesorero, hoy.toString()))).isEqualTo("fecha_cobro_invalida");
        LocalDate sabado = hoy.plusDays(10).with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.SATURDAY));
        assertThat(error(vistaPrevia(tesorero, sabado.toString()))).isEqualTo("fecha_cobro_invalida");
        assertThat(error(vistaPrevia(tesorero, hoy.plusYears(2).toString()))).isEqualTo("fecha_cobro_invalida");

        jdbc.update("UPDATE entidad SET acreedor_sepa_id = NULL WHERE id = ?", entidadA);
        MvcResult sinAcreedor = vistaPrevia(tesorero, fechaCobro);
        assertThat(estado(sinAcreedor)).isEqualTo(422);
        assertThat(error(sinAcreedor)).isEqualTo("datos_acreedor_incompletos");
        assertThat((Boolean) JsonPath.read(cuerpo(tesorero.hacer(get(BASE + "/configuracion"))), "$.acreedorCompleto"))
                .isFalse();
    }

    @Test
    void sinRecibosDomiciliadosNoHayRemesa() throws Exception {
        MvcResult r = vistaPrevia(tesorero, fechaCobro);
        assertThat(estado(r)).isEqualTo(422);
        assertThat(error(r)).isEqualTo("sin_recibos_remesables");
    }

    // --- Autorización y acceso cruzado -------------------------------------------------------------

    @Test
    void verConsultaPeroNoGeneraCargaAnulaNiDescargaYSinTesoreriaNada() throws Exception {
        String uno = crear("Uno", IBAN_PADRE, null);
        mandato(uno, "UNO-1");
        emitir("Cena", "20.00", uno);
        String id = JsonPath.read(cuerpo(generar(tesorero, fechaCobro, "FICHERO_SEPA", "20.00", List.of())), "$.id");

        Navegador lector = personaCon(entidadA, "TESORERIA:VER");
        assertThat(estado(lector.hacer(get(BASE)))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(BASE + "/" + id)))).isEqualTo(200);
        assertThat(estado(vistaPrevia(lector, fechaCobro))).isEqualTo(403);
        assertThat(estado(generar(lector, fechaCobro, "FICHERO_SEPA", "20.00", List.of()))).isEqualTo(403);
        assertThat(estado(lector.hacer(get(BASE + "/" + id + "/xml")))).isEqualTo(403);
        assertThat(estado(lector.hacer(get(BASE + "/" + id + "/relacion")))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(post(BASE + "/" + id + "/carga")))).isEqualTo(403);
        assertThat(estado(anular(lector, id))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(put(BASE + "/configuracion"), "{\"formaEnvio\": \"MANUAL\"}"))))
                .isEqualTo(403);

        Navegador ajeno = personaCon(entidadA, "CENSO:VER");
        assertThat(estado(ajeno.hacer(get(BASE)))).isEqualTo(403);
        assertThat(estado(ajeno.hacer(get(BASE + "/" + id)))).isEqualTo(403);
    }

    @Test
    void ningunaEntidadVeNiTocaLasRemesasDeOtra() throws Exception {
        String uno = crear("Uno", IBAN_PADRE, null);
        mandato(uno, "UNO-1");
        emitir("Cena", "20.00", uno);
        String id = JsonPath.read(cuerpo(generar(tesorero, fechaCobro, "FICHERO_SEPA", "20.00", List.of())), "$.id");
        acreedor(entidadB, "ES68000V87654321");

        assertThat(estado(tesoreroB.hacer(get(BASE + "/" + id)))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacer(get(BASE + "/" + id + "/xml")))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacer(get(BASE + "/" + id + "/relacion")))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(post(BASE + "/" + id + "/carga")))).isEqualTo(404);
        assertThat(estado(anular(tesoreroB, id))).isEqualTo(404);
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroB.hacer(get(BASE))), "$.total")).isZero();
        // B no ve los recibos de A en su vista previa, aunque excluya o adivine pagadores de A.
        assertThat(error(vistaPrevia(tesoreroB, fechaCobro))).isEqualTo("sin_recibos_remesables");
        MvcResult robo = generar(tesoreroB, fechaCobro, "FICHERO_SEPA", "20.00", List.of(uno));
        assertThat(estado(robo)).isIn(409, 422);
        assertThat(fila(reciboDe(uno), "remesa_id")).isEqualTo(id);
        assertThat(fila(reciboDe(uno), "estado")).isEqualTo("REMESADO");
    }

    @Test
    void laMigracionImpideUnReciboRemesadoSinRemesa() throws Exception {
        String uno = crear("Uno", IBAN_PADRE, null);
        mandato(uno, "UNO-1");
        emitir("Cena", "20.00", uno);
        String recibo = reciboDe(uno);
        assertThatThrownBy(() -> jdbc.update("UPDATE recibo SET estado = 'REMESADO' WHERE id = ?", UUID.fromString(recibo)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO cobro (id, entidad_id, recibo_id, fecha, importe, medio, creado_por)
                SELECT gen_random_uuid(), entidad_id, id, current_date, 1, 'DOMICILIACION', creado_por FROM recibo WHERE id = ?""",
                UUID.fromString(recibo))).isInstanceOf(DataIntegrityViolationException.class);
    }

    // --- Auxiliares -------------------------------------------------------------------------------

    private void acreedor(UUID entidad, String id) {
        jdbc.update("UPDATE entidad SET acreedor_sepa_id = ?, iban_cifrado = ? WHERE id = ?", id,
                cifrador.cifrar(IBAN_ENTIDAD), entidad);
    }

    private MvcResult vistaPrevia(Navegador n, String fecha) throws Exception {
        return n.hacerConCsrf(json(post(BASE + "/vista-previa"), "{\"fechaCobro\": \"" + fecha + "\"}"));
    }

    private MvcResult generar(Navegador n, String fecha, String forma, String total, List<String> excluidos)
            throws Exception {
        String lista = excluidos.stream().map(e -> "\"" + e + "\"").reduce((a, b) -> a + "," + b).orElse("");
        return n.hacerConCsrf(json(post(BASE), """
                {"fechaCobro": "%s", "formaEnvio": "%s", "totalEsperado": %s, "pagadoresExcluidos": [%s]}"""
                .formatted(fecha, forma, total, lista)));
    }

    private MvcResult anular(Navegador n, String id) throws Exception {
        return n.hacerConCsrf(json(post(BASE + "/" + id + "/anulacion"), "{\"motivo\": \"El banco rechazó el fichero\"}"));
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
        return jdbc.queryForObject("SELECT id::text FROM recibo WHERE hermano_id = ? ORDER BY numero LIMIT 1",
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
