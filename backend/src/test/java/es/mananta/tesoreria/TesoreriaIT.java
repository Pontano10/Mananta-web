package es.mananta.tesoreria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Cuotas ordinarias y generación de recibos (S27). */
class TesoreriaIT extends PruebaAccesoCruzado {

    private static final String TESORERIA = "/api/tesoreria";
    private static final String HERMANOS = "/api/censo/hermanos";
    private static final String CATEGORIAS = "/api/censo/categorias";
    private static final int EJERCICIO = LocalDate.now(ZoneId.of("Europe/Madrid")).getYear();

    private Navegador tesoreroA;
    private Navegador tesoreroB;

    @BeforeEach
    void tesoreros() throws Exception {
        AUTH.olvidarFallos();
        tesoreroA = personaCon(entidadA, "TESORERIA:EDITAR", "CENSO:EDITAR");
        tesoreroB = personaCon(entidadB, "TESORERIA:EDITAR", "CENSO:EDITAR");
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void generarDosVecesElMismoPeriodoNoDuplicaRecibos() throws Exception {
        importes(tesoreroA, "120.00", "60.00", "0.00");
        for (int i = 1; i <= 3; i++) {
            crear(tesoreroA, "Hermano" + i, "2020-01-10", null);
        }
        crear(tesoreroA, "Jubilado", "2020-01-10", categoria(tesoreroA, "Jubilado"));

        ResumenJson primera = generar(tesoreroA, 12);
        assertThat(primera.recibos).isEqualTo(3);
        assertThat(primera.total).isEqualTo("360.00");
        assertThat(primera.noPagan).isEqualTo(1);
        ResumenJson segunda = generar(tesoreroA, 12);
        assertThat(segunda.recibos).isZero();
        assertThat(segunda.yaExistian).isEqualTo(3);
        assertThat(recibosDe(entidadA)).isEqualTo(3);
        assertThat(jdbc.queryForList("SELECT numero FROM recibo WHERE entidad_id = ? ORDER BY numero", Integer.class,
                entidadA)).containsExactly(1, 2, 3);
    }

    @Test
    void dosGeneracionesALaVezCreanCadaReciboUnaSolaVez() throws Exception {
        importes(tesoreroA, "100.00", "60.00", "0.00");
        for (int i = 1; i <= 6; i++) {
            crear(tesoreroA, "Hermano" + i, "2020-01-10", null);
        }
        ExecutorService hilos = Executors.newFixedThreadPool(3);
        try {
            List<Callable<MvcResult>> tareas = List.of(() -> peticionGenerar(tesoreroA, 12),
                    () -> peticionGenerar(tesoreroA, 12), () -> peticionGenerar(tesoreroA, 12));
            for (Future<MvcResult> f : hilos.invokeAll(tareas)) {
                assertThat(f.get().getResponse().getStatus()).isEqualTo(200);
            }
        } finally {
            hilos.shutdown();
        }
        assertThat(recibosDe(entidadA)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT numero) FROM recibo WHERE entidad_id = ?", Long.class,
                entidadA)).isEqualTo(6);
    }

    // --- Fraccionamiento ----------------------------------------------------------------------------

    @Test
    void unHermanoPuedePagarLaCuotaAnualEnDoceMesesYLaSumaCuadra() throws Exception {
        importes(tesoreroA, "100.00", "60.00", "0.00");
        String mensual = crear(tesoreroA, "Mensual", "2020-01-10", null);
        String anual = crear(tesoreroA, "Anual", "2020-01-10", null);
        assertThat(estado(tesoreroA.hacerConCsrf(json(put(TESORERIA + "/hermanos/" + mensual + "/fraccionamiento"),
                "{\"fraccionamiento\": \"MENSUAL\"}")))).isEqualTo(200);

        assertThat(generar(tesoreroA, 3).recibos).isEqualTo(4);   // 3 mensuales + 1 anual
        assertThat(generar(tesoreroA, 12).recibos).isEqualTo(9);  // los 9 mensuales que faltan
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recibo WHERE hermano_id = ?", Long.class,
                UUID.fromString(mensual))).isEqualTo(12);
        assertThat(jdbc.queryForObject("SELECT sum(importe) FROM recibo WHERE hermano_id = ?", java.math.BigDecimal.class,
                UUID.fromString(mensual))).isEqualByComparingTo("100.00");
        assertThat(jdbc.queryForObject("SELECT importe FROM recibo WHERE hermano_id = ? AND plazo = 12",
                java.math.BigDecimal.class, UUID.fromString(mensual))).isEqualByComparingTo("8.37");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recibo WHERE hermano_id = ?", Long.class,
                UUID.fromString(anual))).isEqualTo(1);
        // Numeración correlativa sin huecos.
        assertThat(jdbc.queryForObject("SELECT max(numero) = count(*) FROM recibo WHERE entidad_id = ?", Boolean.class,
                entidadA)).isTrue();
    }

    @Test
    void cambiarElFraccionamientoDespuesDelPrimerReciboValeDesdeElEjercicioSiguiente() throws Exception {
        importes(tesoreroA, "120.00", "60.00", "0.00");
        String id = crear(tesoreroA, "Cambia", "2020-01-10", null);
        generar(tesoreroA, 1); // un recibo anual
        tesoreroA.hacerConCsrf(json(put(TESORERIA + "/hermanos/" + id + "/fraccionamiento"),
                "{\"fraccionamiento\": \"MENSUAL\"}"));

        String cuota = cuerpo(tesoreroA.hacer(get(TESORERIA + "/hermanos/" + id + "/cuota")));
        assertThat((String) JsonPath.read(cuota, "$.fraccionamientoPropio")).isEqualTo("MENSUAL");
        assertThat((String) JsonPath.read(cuota, "$.fraccionamientoAplicado")).isEqualTo("ANUAL");
        assertThat((Boolean) JsonPath.read(cuota, "$.bloqueado")).isTrue();
        generar(tesoreroA, 12);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recibo WHERE hermano_id = ?", Long.class,
                UUID.fromString(id))).isEqualTo(1);

        // «Como la entidad» quita la excepción.
        tesoreroA.hacerConCsrf(json(put(TESORERIA + "/hermanos/" + id + "/fraccionamiento"),
                "{\"fraccionamiento\": null}"));
        assertThat((Object) JsonPath.read(cuerpo(tesoreroA.hacer(get(TESORERIA + "/hermanos/" + id + "/cuota"))),
                "$.fraccionamientoPropio")).isNull();
    }

    // --- Selección y reglas ----------------------------------------------------------------------------

    @Test
    void sinCuotaEnAlgunaCategoriaConHermanosNoSeGenera() throws Exception {
        crear(tesoreroA, "Sin cuota", "2020-01-10", null);
        MvcResult resultado = peticionGenerar(tesoreroA, 12);
        assertThat(estado(resultado)).isEqualTo(422);
        assertThat(error(resultado)).isEqualTo("importes_incompletos");
        assertThat(recibosDe(entidadA)).isZero();
        // La vista previa avisa sin fallar.
        String previa = cuerpo(tesoreroA.hacer(get(TESORERIA + "/recibos/generacion?hastaMes=12")));
        assertThat((List<String>) JsonPath.read(previa, "$.categoriasSinImporte")).contains("Adulto");
    }

    @Test
    void bajasAltasPosterioresYPagadorSeTratanBien() throws Exception {
        importes(tesoreroA, "100.00", "60.00", "0.00");
        String madre = crearConIban(tesoreroA, "Madre", "2020-01-10", "ES9121000418450200051332");
        String hijo = crear(tesoreroA, "Hijo", "2020-01-10", null);
        String baja = crear(tesoreroA, "Baja", "2020-01-10", null);
        String reciente = crear(tesoreroA, "Reciente", "2020-01-10", null);
        jdbc.update("UPDATE hermano SET fecha_alta = ? WHERE id = ?", LocalDate.of(EJERCICIO + 1, 6, 1),
                UUID.fromString(reciente));
        tesoreroA.hacerConCsrf(json(put(HERMANOS + "/" + hijo), """
                {"nombre": "Hijo", "apellido1": "Prueba", "pagadorId": "%s"}""".formatted(madre)));
        assertThat(estado(tesoreroA.hacerConCsrf(json(post(HERMANOS + "/" + baja + "/baja"),
                "{\"motivo\": \"VOLUNTARIA\"}")))).isEqualTo(200);
        tesoreroA.hacerConCsrf(json(post(HERMANOS + "/" + madre + "/mandatos"),
                "{\"referencia\": \"MADRE-1\", \"fechaFirma\": \"2024-01-10\"}"));

        assertThat(generar(tesoreroA, 12).recibos).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT pagador_id FROM recibo WHERE hermano_id = ?", UUID.class,
                UUID.fromString(hijo))).isEqualTo(UUID.fromString(madre));
        assertThat(jdbc.queryForObject("SELECT forma_pago FROM recibo WHERE hermano_id = ?", String.class,
                UUID.fromString(hijo))).isEqualTo("DOMICILIACION");
        assertThat(jdbc.queryForObject("SELECT forma_pago FROM recibo WHERE hermano_id = ?", String.class,
                UUID.fromString(madre))).isEqualTo("DOMICILIACION");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recibo WHERE hermano_id IN (?, ?)", Long.class,
                UUID.fromString(baja), UUID.fromString(reciente))).isZero();
    }

    @Test
    void elProrrateoDeAltasSoloAfectaAlPlazoDelAlta() throws Exception {
        importes(tesoreroA, "60.00", "60.00", "0.00");
        String id = crear(tesoreroA, "Mayo", "2020-01-10", null);
        jdbc.update("UPDATE hermano SET fecha_alta = ? WHERE id = ?", LocalDate.of(EJERCICIO, 5, 31),
                UUID.fromString(id));
        assertThat(estado(tesoreroA.hacerConCsrf(json(put(TESORERIA + "/cuotas"),
                "{\"fraccionamiento\": \"ANUAL\", \"prorrateoAltas\": true}")))).isEqualTo(200);
        generar(tesoreroA, 12);
        assertThat(jdbc.queryForObject("SELECT importe FROM recibo WHERE hermano_id = ?", java.math.BigDecimal.class,
                UUID.fromString(id))).isEqualByComparingTo("40.00");
        assertThat(jdbc.queryForObject("SELECT prorrateado FROM recibo WHERE hermano_id = ?", Boolean.class,
                UUID.fromString(id))).isTrue();
    }

    @Test
    void cambiarElImporteYRegenerarNoTocaLosRecibosExistentes() throws Exception {
        importes(tesoreroA, "100.00", "60.00", "0.00");
        crear(tesoreroA, "Uno", "2020-01-10", null);
        generar(tesoreroA, 12);
        importes(tesoreroA, "999.00", "60.00", "0.00");
        generar(tesoreroA, 12);
        assertThat(jdbc.queryForList("SELECT importe FROM recibo WHERE entidad_id = ?", java.math.BigDecimal.class,
                entidadA)).hasSize(1).allSatisfy(i -> assertThat(i).isEqualByComparingTo("100.00"));
    }

    @Test
    void deshacerBorraLaUltimaGeneracionSinReutilizarNumeros() throws Exception {
        importes(tesoreroA, "100.00", "60.00", "0.00");
        crear(tesoreroA, "Uno", "2020-01-10", null);
        generar(tesoreroA, 12);
        assertThat(estado(tesoreroA.hacerConCsrf(delete(TESORERIA + "/recibos/generacion/ultima")))).isEqualTo(200);
        assertThat(recibosDe(entidadA)).isZero();
        MvcResult otra = tesoreroA.hacerConCsrf(delete(TESORERIA + "/recibos/generacion/ultima"));
        assertThat(estado(otra)).isEqualTo(404);
        generar(tesoreroA, 12);
        assertThat(jdbc.queryForObject("SELECT numero FROM recibo WHERE entidad_id = ?", Integer.class, entidadA))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM auditoria WHERE entidad_id = ? AND accion IN ('recibos.generar', 'recibos.deshacer')""",
                Long.class, entidadA)).isEqualTo(3);
    }

    @Test
    void deshacerNoSePuedeSiAlgunReciboYaNoEstaPendiente() throws Exception {
        importes(tesoreroA, "100.00", "60.00", "0.00");
        crear(tesoreroA, "Uno", "2020-01-10", null);
        generar(tesoreroA, 12);
        jdbc.execute("ALTER TABLE recibo DROP CONSTRAINT ck_recibo_estado");
        try {
            jdbc.update("UPDATE recibo SET estado = 'COBRADO', importe_cobrado = importe WHERE entidad_id = ?", entidadA);
            MvcResult resultado = tesoreroA.hacerConCsrf(delete(TESORERIA + "/recibos/generacion/ultima"));
            assertThat(estado(resultado)).isEqualTo(409);
            assertThat(error(resultado)).isEqualTo("recibos_con_movimientos");
        } finally {
            jdbc.update("UPDATE recibo SET estado = 'PENDIENTE', importe_cobrado = 0 WHERE entidad_id = ?", entidadA);
            jdbc.execute("ALTER TABLE recibo ADD CONSTRAINT ck_recibo_estado CHECK (estado IN ('PENDIENTE'))");
        }
    }

    @Test
    void elEjercicioFueraDeRangoYElMesInvalidoDan400() throws Exception {
        assertThat(error(tesoreroA.hacer(get(TESORERIA + "/cuotas?ejercicio=" + (EJERCICIO + 5))))).isEqualTo("periodo_no_valido");
        MvcResult mes = tesoreroA.hacerConCsrf(json(post(TESORERIA + "/recibos/generacion"),
                "{\"ejercicio\": %d, \"hastaMes\": 13}".formatted(EJERCICIO)));
        assertThat(estado(mes)).isEqualTo(400);
        assertThat(error(mes)).isEqualTo("periodo_no_valido");
        assertThat(error(tesoreroA.hacerConCsrf(post(TESORERIA + "/cuotas/" + EJERCICIO + "/importes/copiar-anterior"))))
                .isEqualTo("sin_importes_anteriores");
    }

    @Test
    void elListadoFiltraPorMesYTexto() throws Exception {
        importes(tesoreroA, "120.00", "60.00", "0.00");
        crear(tesoreroA, "Antonio", "2020-01-10", null);
        crear(tesoreroA, "Beatriz", "2020-01-10", null);
        tesoreroA.hacerConCsrf(json(put(TESORERIA + "/cuotas"),
                "{\"fraccionamiento\": \"TRIMESTRAL\", \"prorrateoAltas\": false}"));
        generar(tesoreroA, 12);

        String todos = cuerpo(tesoreroA.hacer(get(TESORERIA + "/recibos")));
        assertThat((Integer) JsonPath.read(todos, "$.total")).isEqualTo(8);
        assertThat((Double) JsonPath.read(todos, "$.totalImporte")).isEqualTo(240.0);
        String abril = cuerpo(tesoreroA.hacer(get(TESORERIA + "/recibos?mes=4")));
        assertThat((Integer) JsonPath.read(abril, "$.total")).isEqualTo(2);
        String antonio = cuerpo(tesoreroA.hacer(get(TESORERIA + "/recibos?texto=antonio")));
        assertThat((Integer) JsonPath.read(antonio, "$.total")).isEqualTo(4);
        assertThat((List<String>) JsonPath.read(antonio, "$.elementos[*].hermanoNombre")).allMatch(n -> n.startsWith("Antonio"));
    }

    // --- Autorización ----------------------------------------------------------------------------

    @Test
    void conPermisoDeSoloVerSeConsultaPeroNoSeConfiguraNiSeGenera() throws Exception {
        Navegador lector = personaCon(entidadA, "TESORERIA:VER");
        Navegador sinPermiso = personaCon(entidadA, "CENSO:VER");
        importes(tesoreroA, "100.00", "60.00", "0.00");
        String hermano = crear(tesoreroA, "Uno", "2020-01-10", null);
        generar(tesoreroA, 12);

        assertThat(estado(lector.hacer(get(TESORERIA + "/cuotas")))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(TESORERIA + "/recibos")))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(TESORERIA + "/hermanos/" + hermano + "/cuota")))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(TESORERIA + "/recibos/generacion?hastaMes=12")))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(put(TESORERIA + "/cuotas"),
                "{\"fraccionamiento\": \"MENSUAL\", \"prorrateoAltas\": false}")))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(post(TESORERIA + "/recibos/generacion"),
                "{\"ejercicio\": %d, \"hastaMes\": 12}".formatted(EJERCICIO))))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(put(TESORERIA + "/hermanos/" + hermano + "/fraccionamiento"),
                "{\"fraccionamiento\": \"MENSUAL\"}")))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(delete(TESORERIA + "/recibos/generacion/ultima")))).isEqualTo(403);
        assertThat(estado(sinPermiso.hacer(get(TESORERIA + "/cuotas")))).isEqualTo(403);
        assertThat(estado(sinPermiso.hacer(get(TESORERIA + "/recibos")))).isEqualTo(403);
    }

    // --- Acceso cruzado ----------------------------------------------------------------------------

    @Test
    void laOtraEntidadNoVeNiToca() throws Exception {
        importes(tesoreroA, "100.00", "60.00", "0.00");
        String hermano = crear(tesoreroA, "De A", "2020-01-10", null);
        generar(tesoreroA, 12);
        String categoriaA = categoria(tesoreroA, "Adulto");

        // No ve recibos ni cuotas de A.
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroB.hacer(get(TESORERIA + "/recibos"))), "$.total")).isZero();
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroB.hacer(get(TESORERIA + "/recibos?texto=De"))), "$.total")).isZero();
        assertThat((List<Object>) JsonPath.read(cuerpo(tesoreroB.hacer(get(TESORERIA + "/cuotas"))),
                "$.importes[?(@.importeAnual != null)]")).isEmpty();
        // Un hermano de A es como inexistente.
        assertThat(estado(tesoreroB.hacer(get(TESORERIA + "/hermanos/" + hermano + "/cuota")))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(json(put(TESORERIA + "/hermanos/" + hermano + "/fraccionamiento"),
                "{\"fraccionamiento\": \"MENSUAL\"}")))).isEqualTo(404);
        // Una categoría de A no vale en B.
        MvcResult categoria = tesoreroB.hacerConCsrf(json(put(TESORERIA + "/cuotas/" + EJERCICIO + "/importes"),
                "{\"importes\": [{\"categoriaId\": \"%s\", \"importe\": 10.00}]}".formatted(categoriaA)));
        assertThat(estado(categoria)).isEqualTo(422);
        assertThat(error(categoria)).isEqualTo("categoria_no_encontrada");
        // B no deshace lo de A y B no genera recibos de hermanos de A.
        assertThat(estado(tesoreroB.hacerConCsrf(delete(TESORERIA + "/recibos/generacion/ultima")))).isEqualTo(404);
        importes(tesoreroB, "5.00", "5.00", "5.00");
        assertThat(generar(tesoreroB, 12).recibos).isZero();
        assertThat(recibosDe(entidadA)).isEqualTo(1);
        assertThat(recibosDe(entidadB)).isZero();
    }

    // --- Migración ----------------------------------------------------------------------------

    @Test
    void laBaseDeDatosRechazaImportesInvalidosYRecibosDeOtraEntidad() throws Exception {
        crear(tesoreroA, "Uno", "2020-01-10", null);
        UUID hermanoA = jdbc.queryForObject("SELECT id FROM hermano WHERE entidad_id = ?", UUID.class, entidadA);
        UUID categoriaA = jdbc.queryForObject("SELECT id FROM categoria_cuota WHERE entidad_id = ? LIMIT 1", UUID.class,
                entidadA);
        UUID usuario = jdbc.queryForObject("SELECT id FROM usuario LIMIT 1", UUID.class);
        UUID generacionB = UUID.randomUUID();
        jdbc.update("INSERT INTO recibo_generacion (id, entidad_id, ejercicio, hasta_mes, recibos, total, creado_por) "
                + "VALUES (?, ?, ?, 1, 1, 1, ?)", generacionB, entidadB, EJERCICIO, usuario);
        // Un recibo de B que apunta a un hermano de A rompe la clave foránea compuesta.
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO recibo (id, entidad_id, ejercicio, numero, generacion_id, hermano_id, pagador_id,
                    categoria_cuota_id, fraccionamiento, plazo, plazos, mes_inicio, fecha_inicio, fecha_fin,
                    concepto, importe, forma_pago, creado_por)
                VALUES (?, ?, ?, 1, ?, ?, ?, ?, 'ANUAL', 1, 1, 1, ?, ?, 'x', 10, 'VENTANILLA', ?)""",
                UUID.randomUUID(), entidadB, EJERCICIO, generacionB, hermanoA, hermanoA, categoriaA,
                LocalDate.of(EJERCICIO, 1, 1), LocalDate.of(EJERCICIO, 12, 31), usuario))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO cuota_importe (entidad_id, ejercicio, categoria_cuota_id, importe_anual) VALUES (?, ?, ?, -1)",
                entidadA, EJERCICIO, categoriaA)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    // --- Utilidades ----------------------------------------------------------------------------

    private record ResumenJson(int recibos, String total, int yaExistian, int noPagan) {
    }

    private ResumenJson generar(Navegador n, int hastaMes) throws Exception {
        MvcResult r = peticionGenerar(n, hastaMes);
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        String c = cuerpo(r);
        return new ResumenJson(JsonPath.read(c, "$.recibos"),
                new java.math.BigDecimal(JsonPath.read(c, "$.total").toString()).setScale(2).toPlainString(),
                JsonPath.read(c, "$.yaExistian"), JsonPath.read(c, "$.noPagan"));
    }

    private MvcResult peticionGenerar(Navegador n, int hastaMes) throws Exception {
        return n.hacerConCsrf(json(post(TESORERIA + "/recibos/generacion"),
                "{\"ejercicio\": %d, \"hastaMes\": %d}".formatted(EJERCICIO, hastaMes)));
    }

    /** Cuotas anuales de Adulto, Menor y Jubilado en el ejercicio actual. */
    private void importes(Navegador n, String adulto, String menor, String jubilado) throws Exception {
        MvcResult r = n.hacerConCsrf(json(put(TESORERIA + "/cuotas/" + EJERCICIO + "/importes"), """
                {"importes": [{"categoriaId": "%s", "importe": %s}, {"categoriaId": "%s", "importe": %s},
                              {"categoriaId": "%s", "importe": %s}]}"""
                .formatted(categoria(n, "Adulto"), adulto, categoria(n, "Menor"), menor, categoria(n, "Jubilado"),
                        jubilado)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
    }

    private long recibosDe(UUID entidad) {
        return jdbc.queryForObject("SELECT count(*) FROM recibo WHERE entidad_id = ?", Long.class, entidad);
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

    private String crear(Navegador n, String nombre, String alta, String categoria) throws Exception {
        String cat = categoria == null ? "" : ", \"categoriaId\": \"" + categoria + "\"";
        MvcResult r = n.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba", "fechaAlta": "%s"%s}""".formatted(nombre, alta, cat)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
    }

    private String crearConIban(Navegador n, String nombre, String alta, String iban) throws Exception {
        MvcResult r = n.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba", "fechaAlta": "%s", "iban": "%s"}""".formatted(nombre, alta, iban)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
    }

    private String categoria(Navegador n, String nombre) throws Exception {
        List<String> ids = JsonPath.read(cuerpo(n.hacer(get(CATEGORIAS))), "$[?(@.nombre == '" + nombre + "')].id");
        return ids.getFirst();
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
