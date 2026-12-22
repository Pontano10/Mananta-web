package es.mananta.suscripcion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;
import es.mananta.comun.sepa.GeneradorPain008;
import es.mananta.comun.validacion.Identificadores;

/**
 * Cobro mensual de Mananta a las entidades (S39): solo el SuperAdmin; una cuota por entidad y mes desde el primer mes
 * completo activa, con el importe congelado; remesa SEPA válida; cargar, anular, devoluciones y salidas de una cuota.
 * La base no se vacía entre pruebas: lo de otras entidades se filtra por id y los mandatos se cancelan al acabar.
 */
class CobroEntidadesIT extends PruebaAccesoCruzado {

    private static final String COBROS = "/api/plataforma/cobros";
    private static final String REMESAS = COBROS + "/remesas";
    private static final String CUOTAS = COBROS + "/cuotas";
    private static final String DE_LA_ENTIDAD = "/api/entidad/suscripcion/cobros";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final String IBAN_MANANTA = "ES9121000418450200051332";
    private static final String IBAN_A = "ES7921000813610123456789";
    private static final String IBAN_B = "ES1000492352082414205416";
    private static final String ACREEDOR = Identificadores.acreedorSepaDe("12345678Z", "000");

    Navegador superAdmin;
    YearMonth mes;
    LocalDate fecha;

    @BeforeEach
    void preparar() throws Exception {
        superAdmin = new Navegador(mvc, AUTH);
        superAdmin.entrar(Persona.nueva("Sofía SuperAdmin", "superadmin"));
        mes = YearMonth.now(MADRID);
        fecha = CobroEntidadesService.fechaMinima(LocalDate.now(MADRID));
        MvcResult acreedor = superAdmin.hacerConCsrf(json(put(COBROS + "/acreedor"),
                "{\"nombre\": \"Mananta Software\", \"iban\": \"" + IBAN_MANANTA + "\", \"identificador\": \""
                        + ACREEDOR + "\"}"));
        assertThat(acreedor.getResponse().getStatus()).as(cuerpo(acreedor)).isEqualTo(200);
    }

    /** Lo de otras pruebas no debe entrar en las remesas siguientes. */
    @AfterEach
    void cancelarMandatos() {
        jdbc.update("UPDATE suscripcion_mandato SET estado = 'CANCELADO' WHERE estado = 'VIGENTE'");
    }

    // --- Autorización y acceso cruzado ---------------------------------------------------------------------

    @Test
    void sinRolSuperadminTodaLaApiDeCobrosDa403() throws Exception {
        datos.perfil(usuarioDe(deA), entidadA, "ADMINISTRADOR");
        String remesa = UUID.randomUUID().toString();
        List<MvcResult> resultados = List.of(
                deA.hacer(get(COBROS + "/acreedor")),
                deA.hacerConCsrf(json(put(COBROS + "/acreedor"), "{\"nombre\": \"X\", \"identificador\": \"" + ACREEDOR
                        + "\"}")),
                deA.hacer(get(COBROS + "/configuracion")),
                deA.hacer(get("/api/plataforma/entidades/" + entidadA + "/mandatos")),
                deA.hacerConCsrf(json(post("/api/plataforma/entidades/" + entidadA + "/mandatos"), mandato("MNT-X-01",
                        IBAN_A))),
                deA.hacerConCsrf(json(post(REMESAS + "/vista-previa"), vista(mes, fecha))),
                deA.hacerConCsrf(json(post(REMESAS), generar(mes, fecha, "0"))),
                deA.hacer(get(REMESAS)),
                deA.hacer(get(REMESAS + "/" + remesa)),
                deA.hacer(get(REMESAS + "/" + remesa + "/xml")),
                deA.hacerConCsrf(post(REMESAS + "/" + remesa + "/carga")),
                deA.hacer(get(CUOTAS)),
                deA.hacerConCsrf(post(CUOTAS + "/" + remesa + "/reintento")));
        for (MvcResult r : resultados) {
            assertThat(r.getResponse().getStatus()).as(r.getRequest().getRequestURI()).isEqualTo(403);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM suscripcion_mandato WHERE entidad_id = ?", Long.class,
                entidadA)).isZero();
    }

    @Test
    void cadaEntidadVeSoloSuDomiciliacionYSusCuotas() throws Exception {
        prepararCobrable(entidadA, mes.atDay(1), "MNT-A-" + sufijo(), IBAN_A);
        prepararCobrable(entidadB, mes.atDay(1), "MNT-B-" + sufijo(), IBAN_B);
        generarRemesa(mes);
        datos.perfil(usuarioDe(deA), entidadA, "ADMINISTRADOR");
        datos.perfil(usuarioDe(deB), entidadB, "ADMINISTRADOR");

        MvcResult vista = deA.hacer(get(DE_LA_ENTIDAD));
        assertThat(vista.getResponse().getStatus()).isEqualTo(200);
        String a = cuerpo(vista);
        assertThat((String) JsonPath.read(a, "$.mandato.ibanFinal")).isEqualTo("6789");
        assertThat((String) JsonPath.read(a, "$.acreedorIdentificador")).isEqualTo(ACREEDOR);
        assertThat((List<String>) JsonPath.read(a, "$.cuotas[*].entidadId")).containsOnly(entidadA.toString());
        assertThat((List<String>) JsonPath.read(a, "$.cuotas[*].estado")).containsExactly("REMESADA");
        assertThat(a).doesNotContain(entidadB.toString()).doesNotContain("5416").doesNotContain(IBAN_A);

        String b = cuerpo(deB.hacer(get(DE_LA_ENTIDAD)));
        assertThat((String) JsonPath.read(b, "$.mandato.ibanFinal")).isEqualTo("5416");
        assertThat(b).doesNotContain(entidadA.toString());

        Persona hermano = Persona.nueva("Hermano de A", "hermano");
        datos.perfil(datos.usuarioEn(hermano, entidadA), entidadA, "HERMANO");
        assertThat(entrar(hermano, entidadA).hacer(get(DE_LA_ENTIDAD)).getResponse().getStatus()).isEqualTo(403);
    }

    // --- Acreedor y mandatos -------------------------------------------------------------------------------

    @Test
    void elAcreedorSeValidaYSuIbanNoSeVeNiSeGuardaEnClaro() throws Exception {
        String acreedor = cuerpo(superAdmin.hacer(get(COBROS + "/acreedor")));
        assertThat((String) JsonPath.read(acreedor, "$.ibanFinal")).isEqualTo("1332");
        assertThat((Boolean) JsonPath.read(acreedor, "$.completo")).isTrue();

        MvcResult malId = superAdmin.hacerConCsrf(json(put(COBROS + "/acreedor"),
                "{\"nombre\": \"Mananta\", \"identificador\": \"ES00000X\"}"));
        assertThat(malId.getResponse().getStatus()).isEqualTo(422);
        MvcResult malIban = superAdmin.hacerConCsrf(json(put(COBROS + "/acreedor"),
                "{\"nombre\": \"Mananta\", \"iban\": \"ES0000000000000000000000\", \"identificador\": \"" + ACREEDOR
                        + "\"}"));
        assertThat(malIban.getResponse().getStatus()).isEqualTo(422);
        // Sin IBAN nuevo se queda el guardado.
        MvcResult sinIban = superAdmin.hacerConCsrf(json(put(COBROS + "/acreedor"),
                "{\"nombre\": \"Mananta SL\", \"identificador\": \"" + ACREEDOR + "\"}"));
        assertThat((String) JsonPath.read(cuerpo(sinIban), "$.ibanFinal")).isEqualTo("1332");

        assertThat(jdbc.queryForObject("SELECT acreedor_iban_cifrado FROM suscripcion_configuracion WHERE id = 1",
                String.class)).doesNotContain(IBAN_MANANTA);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE accion = 'suscripcion.acreedor' "
                + "AND detalle::text LIKE ?", Long.class, "%" + IBAN_MANANTA + "%")).isZero();
    }

    @Test
    void unMandatoVigentePorEntidadConReferenciaUnicaYHistorial() throws Exception {
        String api = "/api/plataforma/entidades/" + entidadA + "/mandatos";
        String sugerencias = cuerpo(superAdmin.hacer(get(api)));
        String referencia = JsonPath.read(sugerencias, "$.referenciaSugerida");
        assertThat(referencia).startsWith("MNT-").endsWith("-01");
        assertThat((String) JsonPath.read(sugerencias, "$.titularSugerido")).isEqualTo("Corporacion A de prueba");

        MvcResult creado = superAdmin.hacerConCsrf(json(post(api), mandato(referencia.toLowerCase(), IBAN_A)));
        assertThat(creado.getResponse().getStatus()).as(cuerpo(creado)).isEqualTo(201);
        String mandatoId = JsonPath.read(cuerpo(creado), "$.id");
        assertThat((String) JsonPath.read(cuerpo(creado), "$.referencia")).isEqualTo(referencia);
        assertThat(cuerpo(creado)).doesNotContain(IBAN_A);

        assertThat(error(superAdmin.hacerConCsrf(json(post(api), mandato("OTRA-" + sufijo(), IBAN_B)))))
                .isEqualTo("mandato_vigente_existe");
        String apiB = "/api/plataforma/entidades/" + entidadB + "/mandatos";
        assertThat(error(superAdmin.hacerConCsrf(json(post(apiB), mandato(referencia, IBAN_B)))))
                .isEqualTo("referencia_duplicada");
        MvcResult futura = superAdmin.hacerConCsrf(json(post(apiB), "{\"titular\": \"B\", \"iban\": \"" + IBAN_B
                + "\", \"referencia\": \"MNT-F-" + sufijo() + "\", \"fechaFirma\": \"" + LocalDate.now(MADRID).plusDays(1)
                + "\"}"));
        assertThat(futura.getResponse().getStatus()).isEqualTo(422);
        MvcResult conEspacio = superAdmin.hacerConCsrf(json(post(apiB), mandato("MNT B", IBAN_B)));
        assertThat(conEspacio.getResponse().getStatus()).isEqualTo(422);

        // Cancelar y registrar otro: queda el historial.
        MvcResult cancelado = superAdmin.hacerConCsrf(json(post(api + "/" + mandatoId + "/cancelacion"),
                "{\"motivo\": \"Cambia de banco\"}"));
        assertThat((String) JsonPath.read(cuerpo(cancelado), "$.estado")).isEqualTo("CANCELADO");
        assertThat(superAdmin.hacerConCsrf(json(post(api + "/" + mandatoId + "/cancelacion"),
                "{\"motivo\": \"Otra vez\"}")).getResponse().getStatus()).isEqualTo(409);
        assertThat(superAdmin.hacerConCsrf(json(post(api), mandato("MNT-N-" + sufijo(), IBAN_B))).getResponse()
                .getStatus()).isEqualTo(201);
        String lista = cuerpo(superAdmin.hacer(get(api)));
        assertThat((List<String>) JsonPath.read(lista, "$.historial[*].estado")).containsExactly("VIGENTE", "CANCELADO");
        assertThat((String) JsonPath.read(lista, "$.vigente.ibanFinal")).isEqualTo("5416");
        // Otra entidad no ve los mandatos de A por su ruta; una entidad que no existe, 404.
        assertThat(cuerpo(superAdmin.hacer(get(apiB)))).doesNotContain(mandatoId);
        assertThat(superAdmin.hacer(get("/api/plataforma/entidades/" + UUID.randomUUID() + "/mandatos")).getResponse()
                .getStatus()).isEqualTo(404);
        assertThat(superAdmin.hacerConCsrf(json(post(apiB + "/" + mandatoId + "/cancelacion"),
                "{\"motivo\": \"x\"}")).getResponse().getStatus()).isEqualTo(404);

        assertThat(jdbc.queryForList("SELECT iban_cifrado FROM suscripcion_mandato WHERE entidad_id = ?", String.class,
                entidadA)).noneMatch(c -> c.contains(IBAN_A) || c.contains(IBAN_B));
        assertThat(jdbc.queryForList("SELECT accion FROM auditoria WHERE entidad_id = ? AND recurso = "
                + "'suscripcion_mandato' ORDER BY instante", String.class, entidadA))
                .containsExactly("suscripcion.mandato_crear", "suscripcion.mandato_cancelar", "suscripcion.mandato_crear");
    }

    // --- Remesa: primer mes, importe, fichero e idempotencia -----------------------------------------------

    @Test
    void seCobraDesdeElPrimerMesCompletoConElImporteDelPlanYUnFicheroValido() throws Exception {
        String plan = prepararCobrable(entidadA, mes.atDay(1), "MNT-A-" + sufijo(), IBAN_A);
        prepararCobrable(entidadB, mes.atDay(1).plusDays(1), "MNT-B-" + sufijo(), IBAN_B);
        UUID enPrueba = datos.corporacion("En prueba " + sufijo());
        datos.estadoEntidad(enPrueba, "PRUEBA");
        UUID sinMandato = datos.corporacion("Sin mandato " + sufijo());
        suscripcion(sinMandato, plan, mes.atDay(1));
        UUID suspendida = datos.corporacion("Suspendida " + sufijo());
        suscripcion(suspendida, plan, mes.atDay(1));
        datos.estadoEntidad(suspendida, "SUSPENDIDA");

        String previa = cuerpo(superAdmin.hacerConCsrf(json(post(REMESAS + "/vista-previa"), vista(mes, fecha))));
        assertThat(cargo(previa, entidadA, "importe")).containsExactly(25.0);
        assertThat(cargo(previa, entidadA, "secuencia")).containsExactly("FRST");
        assertThat(cargo(previa, entidadA, "ibanFinal")).containsExactly("6789");
        assertThat(cargo(previa, entidadB, "importe")).isEmpty();
        assertThat(excluida(previa, entidadB, "motivo")).containsExactly("ANTES_DEL_PRIMER_MES");
        assertThat(excluida(previa, entidadB, "desde")).containsExactly(mes.plusMonths(1).toString());
        assertThat(excluida(previa, enPrueba, "motivo")).containsExactly("EN_PRUEBA");
        assertThat(excluida(previa, sinMandato, "motivo")).containsExactly("SIN_MANDATO");
        assertThat(excluida(previa, suspendida, "motivo")).containsExactly("SUSPENDIDA");
        assertThat(previa).doesNotContain(IBAN_A);

        String detalle = generarRemesa(mes);
        String remesa = JsonPath.read(detalle, "$.remesa.id");
        assertThat((String) JsonPath.read(detalle, "$.remesa.referencia")).matches("MAN-\\d{4}-\\d{4}");
        assertThat(jdbc.queryForMap("SELECT importe, estado, plan_nombre, hermanos FROM suscripcion_cuota "
                + "WHERE entidad_id = ? AND mes = ?", entidadA, mes.atDay(1)))
                .containsEntry("importe", new BigDecimal("25.00")).containsEntry("estado", "REMESADA")
                .containsEntry("hermanos", 0);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM suscripcion_cuota WHERE entidad_id IN (?, ?, ?)",
                Long.class, entidadB, enPrueba, suspendida)).isZero();
        // Sin mandato su mes no se pierde: queda pendiente para la siguiente remesa (E9).
        assertThat(jdbc.queryForList("SELECT estado FROM suscripcion_cuota WHERE entidad_id = ? AND mes = ?",
                String.class, sinMandato, mes.atDay(1))).containsExactly("PENDIENTE");

        // Fichero válido, idéntico en cada descarga y sin IBAN en claro en la base.
        MvcResult xml = superAdmin.hacer(get(REMESAS + "/" + remesa + "/xml"));
        assertThat(xml.getResponse().getStatus()).isEqualTo(200);
        byte[] fichero = xml.getResponse().getContentAsByteArray();
        GeneradorPain008.validar(fichero);
        String texto = new String(fichero, StandardCharsets.UTF_8);
        assertThat(texto).contains(IBAN_A).contains(IBAN_MANANTA).contains(ACREEDOR).contains("<SeqTp>FRST</SeqTp>")
                .contains("Cuota Mananta Corporacion A de prueba");
        assertThat(superAdmin.hacer(get(REMESAS + "/" + remesa + "/xml")).getResponse().getContentAsByteArray())
                .isEqualTo(fichero);
        assertThat(jdbc.queryForObject("SELECT xml_cifrado FROM suscripcion_remesa WHERE id = ?::uuid", String.class,
                remesa)).doesNotContain(IBAN_A);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE accion = 'suscripcion_remesa.descargar' "
                + "AND recurso_id = ?", Long.class, remesa)).isEqualTo(2);

        // El importe queda congelado aunque cambie el plan.
        superAdmin.hacerConCsrf(json(put("/api/plataforma/planes/" + plan),
                "{\"nombre\": \"Plan " + sufijo() + "\", \"tramos\": [{\"importe\": 99}]}"));
        assertThat(jdbc.queryForObject("SELECT importe FROM suscripcion_cuota WHERE entidad_id = ? AND mes = ?",
                BigDecimal.class, entidadA, mes.atDay(1))).isEqualByComparingTo("25");

        // Repetir el mismo mes no duplica la cuota.
        String otra = cuerpo(superAdmin.hacerConCsrf(json(post(REMESAS + "/vista-previa"), vista(mes, fecha))));
        assertThat(excluida(otra, entidadA, "motivo")).containsExactly("YA_INCLUIDA");

        // Cargar: antes de la fecha no; después, cuota cobrada y el mandato pasa a RCUR.
        assertThat(error(superAdmin.hacerConCsrf(post(REMESAS + "/" + remesa + "/carga"))))
                .isEqualTo("antes_de_fecha_cobro");
        jdbc.update("UPDATE suscripcion_remesa SET fecha_cobro = ? WHERE id = ?::uuid",
                LocalDate.now(MADRID).minusDays(1), remesa);
        String cargada = cuerpo(superAdmin.hacerConCsrf(post(REMESAS + "/" + remesa + "/carga")));
        assertThat((String) JsonPath.read(cargada, "$.remesa.estado")).isEqualTo("CARGADA");
        assertThat(jdbc.queryForMap("SELECT estado, medio_cobro FROM suscripcion_cuota WHERE entidad_id = ? AND mes = ?",
                entidadA, mes.atDay(1))).containsEntry("estado", "COBRADA").containsEntry("medio_cobro", "DOMICILIACION");
        assertThat(error(superAdmin.hacerConCsrf(post(REMESAS + "/" + remesa + "/carga"))))
                .isEqualTo("remesa_no_generada");

        String siguiente = cuerpo(superAdmin.hacerConCsrf(json(post(REMESAS + "/vista-previa"),
                vista(mes.plusMonths(1), fecha))));
        assertThat(cargo(siguiente, entidadA, "secuencia")).containsExactly("RCUR");
        assertThat(cargo(siguiente, entidadA, "importe")).containsExactly(99.0);
        assertThat(cargo(siguiente, entidadB, "secuencia")).containsExactly("FRST");

        assertThat(error(superAdmin.hacerConCsrf(json(post(REMESAS + "/vista-previa"), vista(mes.plusMonths(2), fecha)))))
                .isEqualTo("validacion");
    }

    @Test
    void desmarcarUnaEntidadDejaSuCuotaPendienteYUnTotalDistintoDa409() throws Exception {
        prepararCobrable(entidadA, mes.atDay(1), "MNT-A-" + sufijo(), IBAN_A);
        prepararCobrable(entidadB, mes.atDay(1), "MNT-B-" + sufijo(), IBAN_B);
        String previa = cuerpo(superAdmin.hacerConCsrf(json(post(REMESAS + "/vista-previa"), vista(mes, fecha))));
        double total = ((Number) JsonPath.read(previa, "$.total")).doubleValue();

        MvcResult cambiado = superAdmin.hacerConCsrf(json(post(REMESAS), generar(mes, fecha,
                BigDecimal.valueOf(total + 1).toPlainString())));
        assertThat(error(cambiado)).isEqualTo("cuotas_cambiadas");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM suscripcion_cuota WHERE entidad_id IN (?, ?)", Long.class,
                entidadA, entidadB)).isZero();

        String cuerpoGenerar = "{\"mes\": \"" + mes + "\", \"fechaCobro\": \"" + fecha + "\", \"entidadesExcluidas\": [\""
                + entidadB + "\"], \"totalEsperado\": " + BigDecimal.valueOf(total - 25).toPlainString() + "}";
        MvcResult generada = superAdmin.hacerConCsrf(json(post(REMESAS), cuerpoGenerar));
        assertThat(generada.getResponse().getStatus()).as(cuerpo(generada)).isEqualTo(201);
        // Desmarcada: su mes queda pendiente, no se pierde (E9).
        assertThat(jdbc.queryForList("SELECT estado FROM suscripcion_cuota WHERE entidad_id = ?", String.class,
                entidadB)).containsExactly("PENDIENTE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM suscripcion_cuota WHERE entidad_id = ?", Long.class,
                entidadA)).isEqualTo(1);

        // En la remesa del mes siguiente entra con los dos meses en un solo cargo.
        String siguiente = generarRemesa(mes.plusMonths(1));
        assertThat((List<List<String>>) JsonPath.read(siguiente, "$.adeudos[?(@.entidadId == '" + entidadB + "')].meses"))
                .containsExactly(List.of(mes.toString(), mes.plusMonths(1).toString()));
        assertThat((List<List<String>>) JsonPath.read(siguiente, "$.adeudos[?(@.entidadId == '" + entidadA + "')].meses"))
                .containsExactly(List.of(mes.plusMonths(1).toString()));
    }

    @Test
    void conElMandatoCaducadoNoSeCobraYElMesQuedaPendiente() throws Exception {
        prepararCobrable(entidadA, mes.atDay(1), "MNT-A-" + sufijo(), IBAN_A);
        // Firmado hace más de 36 meses y sin cobros desde entonces.
        jdbc.update("UPDATE suscripcion_mandato SET fecha_firma = ? WHERE entidad_id = ? AND estado = 'VIGENTE'",
                fecha.minusMonths(36).minusDays(1), entidadA);
        String previa = cuerpo(superAdmin.hacerConCsrf(json(post(REMESAS + "/vista-previa"), vista(mes, fecha))));
        assertThat(cargo(previa, entidadA, "importe")).isEmpty();
        assertThat(excluida(previa, entidadA, "motivo")).containsExactly("MANDATO_CADUCADO");
        // Con un día menos de antigüedad aún vale.
        jdbc.update("UPDATE suscripcion_mandato SET fecha_firma = ? WHERE entidad_id = ? AND estado = 'VIGENTE'",
                fecha.minusMonths(36), entidadA);
        String vale = cuerpo(superAdmin.hacerConCsrf(json(post(REMESAS + "/vista-previa"), vista(mes, fecha))));
        assertThat(cargo(vale, entidadA, "importe")).containsExactly(25.0);
        jdbc.update("UPDATE suscripcion_mandato SET fecha_firma = ? WHERE entidad_id = ? AND estado = 'VIGENTE'",
                fecha.minusMonths(36).minusDays(1), entidadA);

        // Otra entidad sí cobrable para poder generar la remesa: la caducada deja su mes pendiente.
        prepararCobrable(entidadB, mes.atDay(1), "MNT-B-" + sufijo(), IBAN_B);
        generarRemesa(mes);
        assertThat(jdbc.queryForList("SELECT estado FROM suscripcion_cuota WHERE entidad_id = ?", String.class,
                entidadA)).containsExactly("PENDIENTE");
    }

    @Test
    void dosGeneracionesALaVezSoloCreanUnaRemesa() throws Exception {
        prepararCobrable(entidadA, mes.atDay(1), "MNT-A-" + sufijo(), IBAN_A);
        String previa = cuerpo(superAdmin.hacerConCsrf(json(post(REMESAS + "/vista-previa"), vista(mes, fecha))));
        String total = JsonPath.read(previa, "$.total").toString();
        // Un navegador por hilo (cada uno guarda sus cookies).
        Navegador otro = new Navegador(mvc, AUTH);
        otro.entrar(Persona.nueva("Otra SuperAdmin", "superadmin"));
        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        try {
            var uno = hilos.submit(() -> {
                salida.await();
                return superAdmin.hacerConCsrf(json(post(REMESAS), generar(mes, fecha, total)));
            });
            var dos = hilos.submit(() -> {
                salida.await();
                return otro.hacerConCsrf(json(post(REMESAS), generar(mes, fecha, total)));
            });
            salida.countDown();
            List<Integer> estados = List.of(uno.get().getResponse().getStatus(), dos.get().getResponse().getStatus());
            assertThat(estados).containsExactlyInAnyOrder(201, 409);
        } finally {
            hilos.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM suscripcion_cuota WHERE entidad_id = ?", Long.class,
                entidadA)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM suscripcion_adeudo WHERE entidad_id = ?", Long.class,
                entidadA)).isEqualTo(1);
    }

    // --- Anular, devoluciones y cuotas por resolver ---------------------------------------------------------

    @Test
    void anularDevuelveLasCuotasYLasDevolucionesSeResuelvenAMano() throws Exception {
        prepararCobrable(entidadA, mes.atDay(1), "MNT-A-" + sufijo(), IBAN_A);
        String primera = JsonPath.read(generarRemesa(mes), "$.remesa.id");

        MvcResult anulada = superAdmin.hacerConCsrf(json(post(REMESAS + "/" + primera + "/anulacion"),
                "{\"motivo\": \"El banco la rechazó\"}"));
        assertThat((String) JsonPath.read(cuerpo(anulada), "$.remesa.estado")).isEqualTo("ANULADA");
        assertThat(jdbc.queryForObject("SELECT estado FROM suscripcion_cuota WHERE entidad_id = ? AND mes = ?",
                String.class, entidadA, mes.atDay(1))).isEqualTo("PENDIENTE");

        // La pendiente entra junto a la del mes siguiente, en un solo cargo y aún como FRST.
        String previa = cuerpo(superAdmin.hacerConCsrf(json(post(REMESAS + "/vista-previa"),
                vista(mes.plusMonths(1), fecha))));
        assertThat(cargo(previa, entidadA, "importe")).containsExactly(50.0);
        assertThat(cargo(previa, entidadA, "secuencia")).containsExactly("FRST");
        String detalle = generarRemesa(mes.plusMonths(1));
        String segunda = JsonPath.read(detalle, "$.remesa.id");
        String adeudo = ((List<String>) JsonPath.read(detalle, "$.adeudos[?(@.entidadId == '" + entidadA + "')].id"))
                .getFirst();
        assertThat((List<List<String>>) JsonPath.read(detalle, "$.adeudos[?(@.entidadId == '" + entidadA + "')].meses"))
                .containsExactly(List.of(mes.toString(), mes.plusMonths(1).toString()));

        // Devolución: solo en una remesa cargada.
        String devolucion = REMESAS + "/" + segunda + "/adeudos/" + adeudo + "/devolucion";
        assertThat(error(superAdmin.hacerConCsrf(json(post(devolucion), "{\"motivo\": \"AM04\"}"))))
                .isEqualTo("remesa_no_cargada");
        jdbc.update("UPDATE suscripcion_remesa SET fecha_cobro = ? WHERE id = ?::uuid",
                LocalDate.now(MADRID).minusDays(1), segunda);
        superAdmin.hacerConCsrf(post(REMESAS + "/" + segunda + "/carga"));
        assertThat(superAdmin.hacerConCsrf(json(post(devolucion), "{\"motivo\": \"XX99\"}")).getResponse().getStatus())
                .isEqualTo(422);
        MvcResult devuelto = superAdmin.hacerConCsrf(json(post(devolucion), "{\"motivo\": \"AM04\"}"));
        assertThat((Integer) JsonPath.read(cuerpo(devuelto), "$.remesa.devueltos")).isEqualTo(1);
        assertThat(error(superAdmin.hacerConCsrf(json(post(devolucion), "{\"motivo\": \"AM04\"}"))))
                .isEqualTo("adeudo_ya_devuelto");
        assertThat(jdbc.queryForList("SELECT estado FROM suscripcion_cuota WHERE entidad_id = ? ORDER BY mes",
                String.class, entidadA)).containsExactly("DEVUELTA", "DEVUELTA");
        // La devolución abre el impago de la entidad (S40).
        assertThat(jdbc.queryForObject("SELECT count(*) FROM suscripcion_cuota WHERE entidad_id = ? AND devuelta_el IS NOT NULL",
                Long.class, entidadA)).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT estado FROM suscripcion_impago WHERE entidad_id = ?", String.class,
                entidadA)).containsExactly("ABIERTO");

        // Con cuotas devueltas sin resolver, la entidad no entra.
        String otra = cuerpo(superAdmin.hacerConCsrf(json(post(REMESAS + "/vista-previa"),
                vista(mes.plusMonths(1), fecha))));
        assertThat(excluida(otra, entidadA, "motivo")).containsExactly("CUOTAS_DEVUELTAS");

        // Las tres salidas de una cuota.
        String porResolver = cuerpo(superAdmin.hacer(get(CUOTAS + "?entidad=" + entidadA)));
        List<String> ids = JsonPath.read(porResolver, "$.elementos[*].id");
        assertThat(ids).hasSize(2);
        String deMesSiguiente = ids.get(0);
        String delMes = ids.get(1);
        MvcResult cobrada = superAdmin.hacerConCsrf(json(post(CUOTAS + "/" + delMes + "/cobro"),
                "{\"fecha\": \"" + LocalDate.now(MADRID) + "\"}"));
        assertThat((String) JsonPath.read(cuerpo(cobrada), "$.medioCobro")).isEqualTo("TRANSFERENCIA");
        assertThat(error(superAdmin.hacerConCsrf(post(CUOTAS + "/" + delMes + "/reintento"))))
                .isEqualTo("cuota_no_modificable");
        MvcResult reintento = superAdmin.hacerConCsrf(post(CUOTAS + "/" + deMesSiguiente + "/reintento"));
        assertThat((String) JsonPath.read(cuerpo(reintento), "$.estado")).isEqualTo("PENDIENTE");
        MvcResult anuladaCuota = superAdmin.hacerConCsrf(json(post(CUOTAS + "/" + deMesSiguiente + "/anulacion"),
                "{\"motivo\": \"Condonada\"}"));
        assertThat((String) JsonPath.read(cuerpo(anuladaCuota), "$.estado")).isEqualTo("ANULADA");
        assertThat(error(superAdmin.hacerConCsrf(json(post(CUOTAS + "/" + deMesSiguiente + "/anulacion"),
                "{\"motivo\": \"Otra\"}")))).isEqualTo("cuota_no_modificable");
        assertThat(superAdmin.hacerConCsrf(post(CUOTAS + "/" + UUID.randomUUID() + "/reintento")).getResponse()
                .getStatus()).isEqualTo(404);

        // Cobrada una y anulada la otra, el impago queda resuelto (S40).
        assertThat(jdbc.queryForList("SELECT estado FROM suscripcion_impago WHERE entidad_id = ?", String.class,
                entidadA)).containsExactly("RESUELTO");

        // Una cuota anulada no se vuelve a generar.
        String ultima = cuerpo(superAdmin.hacerConCsrf(json(post(REMESAS + "/vista-previa"),
                vista(mes.plusMonths(1), fecha))));
        assertThat(excluida(ultima, entidadA, "motivo")).containsExactly("YA_INCLUIDA");
        assertThat(jdbc.queryForList("SELECT accion FROM auditoria WHERE entidad_id = ? AND recurso = "
                + "'suscripcion_cuota' ORDER BY instante", String.class, entidadA)).containsExactly(
                        "suscripcion_cuota.cobrar", "suscripcion_cuota.reintentar", "suscripcion_cuota.anular");
    }

    @Test
    void sinDatosDelAcreedorNoSeGeneraNadaYLaFechaDebeSerHabil() throws Exception {
        jdbc.update("UPDATE suscripcion_configuracion SET acreedor_nombre = NULL WHERE id = 1");
        try {
            assertThat(error(superAdmin.hacerConCsrf(json(post(REMESAS + "/vista-previa"), vista(mes, fecha)))))
                    .isEqualTo("datos_acreedor_incompletos");
            assertThat((Boolean) JsonPath.read(cuerpo(superAdmin.hacer(get(COBROS + "/configuracion"))),
                    "$.acreedorCompleto")).isFalse();
        } finally {
            jdbc.update("UPDATE suscripcion_configuracion SET acreedor_nombre = 'Mananta Software' WHERE id = 1");
        }
        assertThat(error(superAdmin.hacerConCsrf(json(post(REMESAS + "/vista-previa"),
                vista(mes, LocalDate.now(MADRID)))))).isEqualTo("fecha_cobro_invalida");
    }

    @Test
    void elPrimerMesEsElPrimeroQueEmpiezaEnActivaDesdeODespues() {
        assertThat(CobroEntidadesService.primerMes(LocalDate.of(2027, 3, 1))).isEqualTo(YearMonth.of(2027, 3));
        assertThat(CobroEntidadesService.primerMes(LocalDate.of(2027, 3, 2))).isEqualTo(YearMonth.of(2027, 4));
        assertThat(CobroEntidadesService.primerMes(LocalDate.of(2027, 12, 31))).isEqualTo(YearMonth.of(2028, 1));
    }

    // --- Utilidades ----------------------------------------------------------------------------------------

    /** Plan de 25 € al mes, activa desde la fecha indicada y con mandato vigente. Devuelve el plan. */
    private String prepararCobrable(UUID entidad, LocalDate activaDesde, String referencia, String iban)
            throws Exception {
        MvcResult plan = superAdmin.hacerConCsrf(json(post("/api/plataforma/planes"),
                "{\"nombre\": \"Plan " + sufijo() + "\", \"tramos\": [{\"importe\": 25}]}"));
        assertThat(plan.getResponse().getStatus()).as(cuerpo(plan)).isEqualTo(201);
        String planId = JsonPath.read(cuerpo(plan), "$.id");
        suscripcion(entidad, planId, activaDesde);
        MvcResult m = superAdmin.hacerConCsrf(json(post("/api/plataforma/entidades/" + entidad + "/mandatos"),
                mandato(referencia, iban)));
        assertThat(m.getResponse().getStatus()).as(cuerpo(m)).isEqualTo(201);
        return planId;
    }

    private void suscripcion(UUID entidad, String plan, LocalDate activaDesde) {
        jdbc.update("INSERT INTO suscripcion_entidad (entidad_id, plan_id, activa_desde) VALUES (?, ?::uuid, ?) "
                + "ON CONFLICT (entidad_id) DO UPDATE SET plan_id = EXCLUDED.plan_id, activa_desde = EXCLUDED.activa_desde",
                entidad, plan, activaDesde);
    }

    /** Vista previa y generación con su total; devuelve el detalle. */
    private String generarRemesa(YearMonth mesCobro) throws Exception {
        MvcResult previa = superAdmin.hacerConCsrf(json(post(REMESAS + "/vista-previa"), vista(mesCobro, fecha)));
        assertThat(previa.getResponse().getStatus()).as(cuerpo(previa)).isEqualTo(200);
        String total = JsonPath.read(cuerpo(previa), "$.total").toString();
        MvcResult generada = superAdmin.hacerConCsrf(json(post(REMESAS), generar(mesCobro, fecha, total)));
        assertThat(generada.getResponse().getStatus()).as(cuerpo(generada)).isEqualTo(201);
        return cuerpo(generada);
    }

    private static List<Object> cargo(String vista, UUID entidad, String campo) {
        return JsonPath.read(vista, "$.cargos[?(@.entidadId == '" + entidad + "')]." + campo);
    }

    private static List<Object> excluida(String vista, UUID entidad, String campo) {
        return JsonPath.read(vista, "$.excluidas[?(@.entidadId == '" + entidad + "')]." + campo);
    }

    private static String mandato(String referencia, String iban) {
        return "{\"titular\": \"Titular\", \"iban\": \"" + iban + "\", \"referencia\": \"" + referencia
                + "\", \"fechaFirma\": \"2026-01-15\"}";
    }

    private static String vista(YearMonth mes, LocalDate fecha) {
        return "{\"mes\": \"" + mes + "\", \"fechaCobro\": \"" + fecha + "\"}";
    }

    private static String generar(YearMonth mes, LocalDate fecha, String total) {
        return "{\"mes\": \"" + mes + "\", \"fechaCobro\": \"" + fecha + "\", \"totalEsperado\": " + total + "}";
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

    private static String sufijo() {
        return UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder peticion, String cuerpo) {
        return peticion.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }
}
