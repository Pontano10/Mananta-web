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

/** Cuotas extraordinarias (S28). */
class ExtraordinariasIT extends PruebaAccesoCruzado {

    private static final String BASE = "/api/tesoreria/extraordinarias";
    private static final String HERMANOS = "/api/censo/hermanos";
    private static final String CATEGORIAS = "/api/censo/categorias";
    private static final int EJERCICIO = LocalDate.now(ZoneId.of("Europe/Madrid")).getYear();
    private static final String FECHA = EJERCICIO + "-06-15";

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
    void emitirACadaHermanoDeAltaCreaUnReciboYRepetirNoDuplica() throws Exception {
        crear(tesoreroA, "Uno");
        crear(tesoreroA, "Dos");
        String baja = crear(tesoreroA, "Baja");
        assertThat(estado(tesoreroA.hacerConCsrf(json(post(HERMANOS + "/" + baja + "/baja"),
                "{\"motivo\": \"VOLUNTARIA\"}")))).isEqualTo(200);
        String cuota = nueva(tesoreroA, "Túnicas", "25.00", 1, "TODOS", "", "");

        MvcResult previa = tesoreroA.hacer(get(BASE + "/" + cuota + "/vista-previa"));
        assertThat((Integer) JsonPath.read(cuerpo(previa), "$.recibos")).isEqualTo(2);
        assertThat(new BigDecimal(JsonPath.read(cuerpo(previa), "$.total").toString())).isEqualByComparingTo("50.00");
        assertThat(recibosDe(entidadA)).isZero();

        assertThat(emitir(tesoreroA, cuota).recibos).isEqualTo(2);
        ResumenJson otra = emitir(tesoreroA, cuota);
        assertThat(otra.recibos).isZero();
        assertThat(otra.yaExistian).isEqualTo(2);
        assertThat(recibosDe(entidadA)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recibo WHERE hermano_id = ?", Long.class,
                UUID.fromString(baja))).isZero();
        assertThat(jdbc.queryForObject("SELECT estado FROM cuota_extraordinaria WHERE id = ?", String.class,
                UUID.fromString(cuota))).isEqualTo("EMITIDA");
        assertThat(jdbc.queryForObject("SELECT concepto FROM recibo WHERE entidad_id = ? LIMIT 1", String.class,
                entidadA)).isEqualTo("Túnicas");
    }

    @Test
    void dosEmisionesALaVezCreanCadaReciboUnaSolaVez() throws Exception {
        for (int i = 1; i <= 6; i++) {
            crear(tesoreroA, "Hermano" + i);
        }
        String cuota = nueva(tesoreroA, "Cena", "10.00", 2, "TODOS", "", "");
        ExecutorService hilos = Executors.newFixedThreadPool(3);
        try {
            List<Callable<MvcResult>> tareas = List.of(() -> peticionEmitir(tesoreroA, cuota),
                    () -> peticionEmitir(tesoreroA, cuota), () -> peticionEmitir(tesoreroA, cuota));
            for (Future<MvcResult> f : hilos.invokeAll(tareas)) {
                assertThat(f.get().getResponse().getStatus()).isEqualTo(200);
            }
        } finally {
            hilos.shutdown();
        }
        assertThat(recibosDe(entidadA)).isEqualTo(12);
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT (ejercicio, numero)) FROM recibo WHERE entidad_id = ?",
                Long.class, entidadA)).isEqualTo(12);
    }

    // --- Selección y plazos -----------------------------------------------------------------------

    @Test
    void seEmiteSoloALasCategoriasYALosHermanosElegidos() throws Exception {
        String adulto = crear(tesoreroA, "Adulto");
        String menor = crearConCategoria(tesoreroA, "Menor", categoria(tesoreroA, "Menor"));
        String otro = crear(tesoreroA, "Otro");

        String porCategoria = nueva(tesoreroA, "Menores", "5.00", 1, "CATEGORIAS",
                ", \"categorias\": [\"" + categoria(tesoreroA, "Menor") + "\"]", "");
        assertThat(emitir(tesoreroA, porCategoria).recibos).isEqualTo(1);
        assertThat(hermanosConRecibo(porCategoria)).containsExactly(UUID.fromString(menor));

        String concretos = nueva(tesoreroA, "Dos", "7.00", 1, "HERMANOS", "",
                ", \"hermanos\": [\"" + adulto + "\", \"" + otro + "\"]");
        assertThat(emitir(tesoreroA, concretos).recibos).isEqualTo(2);
        assertThat(hermanosConRecibo(concretos)).containsExactlyInAnyOrder(UUID.fromString(adulto),
                UUID.fromString(otro));
    }

    @Test
    void elFraccionamientoReparteLosCentimosYLosPlazosSeNumeranConLosOrdinarios() throws Exception {
        crear(tesoreroA, "Uno");
        String cuota = nueva(tesoreroA, "Obras", "100.00", 3, "TODOS", "", "");
        // Un recibo ordinario previo ocupa el número 1 del ejercicio: el correlativo es común.
        UUID usuario = jdbc.queryForObject("SELECT id FROM usuario LIMIT 1", UUID.class);
        jdbc.update("INSERT INTO recibo_contador (entidad_id, ejercicio, ultimo) VALUES (?, ?, 5)", entidadA, EJERCICIO);
        assertThat(usuario).isNotNull();

        assertThat(emitir(tesoreroA, cuota).recibos).isEqualTo(3);
        List<BigDecimal> importes = jdbc.queryForList(
                "SELECT importe FROM recibo WHERE cuota_extraordinaria_id = ? ORDER BY plazo", BigDecimal.class,
                UUID.fromString(cuota));
        assertThat(importes).usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactly(new BigDecimal("33.33"), new BigDecimal("33.33"), new BigDecimal("33.34"));
        assertThat(jdbc.queryForList("SELECT concepto FROM recibo WHERE cuota_extraordinaria_id = ? ORDER BY plazo",
                String.class, UUID.fromString(cuota))).containsExactly("Obras, plazo 1 de 3", "Obras, plazo 2 de 3",
                        "Obras, plazo 3 de 3");
        assertThat(jdbc.queryForList("SELECT numero FROM recibo WHERE cuota_extraordinaria_id = ? ORDER BY plazo",
                Integer.class, UUID.fromString(cuota))).containsExactly(6, 7, 8);
    }

    @Test
    void elPagadorYLaFormaDePagoSalenDelCenso() throws Exception {
        String madre = crearConIban(tesoreroA, "Madre", "ES9121000418450200051332");
        String hijo = crear(tesoreroA, "Hijo");
        tesoreroA.hacerConCsrf(json(put(HERMANOS + "/" + hijo), """
                {"nombre": "Hijo", "apellido1": "Prueba", "pagadorId": "%s"}""".formatted(madre)));
        tesoreroA.hacerConCsrf(json(post(HERMANOS + "/" + madre + "/mandatos"),
                "{\"referencia\": \"MADRE-1\", \"fechaFirma\": \"2024-01-10\"}"));
        emitir(tesoreroA, nueva(tesoreroA, "Viaje", "9.00", 1, "TODOS", "", ""));
        assertThat(jdbc.queryForObject("SELECT pagador_id FROM recibo WHERE hermano_id = ?", UUID.class,
                UUID.fromString(hijo))).isEqualTo(UUID.fromString(madre));
        assertThat(jdbc.queryForObject("SELECT forma_pago FROM recibo WHERE hermano_id = ?", String.class,
                UUID.fromString(hijo))).isEqualTo("DOMICILIACION");
    }

    // --- Añadir, quitar y retirar ---------------------------------------------------------------

    @Test
    void sePuedeAnadirQuitarYRetirarMientrasLosRecibosSigaPendientes() throws Exception {
        String uno = crear(tesoreroA, "Uno");
        String dos = crear(tesoreroA, "Dos");
        String cuota = nueva(tesoreroA, "Salida", "12.00", 1, "HERMANOS", "", ", \"hermanos\": [\"" + uno + "\"]");
        assertThat(estado(tesoreroA.hacerConCsrf(json(post(BASE + "/" + cuota + "/hermanos"),
                "{\"hermanos\": [\"" + dos + "\"]}")))).as("sin emitir").isEqualTo(409);
        emitir(tesoreroA, cuota);

        MvcResult anadido = tesoreroA.hacerConCsrf(json(post(BASE + "/" + cuota + "/hermanos"),
                "{\"hermanos\": [\"" + dos + "\", \"" + uno + "\"]}"));
        assertThat(estado(anadido)).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(anadido), "$.recibos")).isEqualTo(1);
        assertThat(recibosDe(entidadA)).isEqualTo(2);

        assertThat(estado(tesoreroA.hacerConCsrf(delete(BASE + "/" + cuota + "/hermanos/" + dos)))).isEqualTo(204);
        assertThat(recibosDe(entidadA)).isEqualTo(1);
        assertThat(estado(tesoreroA.hacerConCsrf(delete(BASE + "/" + cuota + "/hermanos/" + dos)))).isEqualTo(404);

        assertThat(estado(tesoreroA.hacerConCsrf(delete(BASE + "/" + cuota + "/emision")))).isEqualTo(204);
        assertThat(recibosDe(entidadA)).isZero();
        assertThat(jdbc.queryForObject("SELECT estado FROM cuota_extraordinaria WHERE id = ?", String.class,
                UUID.fromString(cuota))).isEqualTo("BORRADOR");
        // La selección elegida se conserva y se puede volver a emitir.
        assertThat(emitir(tesoreroA, cuota).recibos).isEqualTo(1);
    }

    @Test
    void retirarOQuitarConRecibosYaMovidosDa409() throws Exception {
        String uno = crear(tesoreroA, "Uno");
        String cuota = nueva(tesoreroA, "Cuota", "12.00", 1, "TODOS", "", "");
        emitir(tesoreroA, cuota);
        try {
            jdbc.update("UPDATE recibo SET estado = 'COBRADO', importe_cobrado = importe WHERE entidad_id = ?", entidadA);
            MvcResult retirar = tesoreroA.hacerConCsrf(delete(BASE + "/" + cuota + "/emision"));
            assertThat(estado(retirar)).isEqualTo(409);
            assertThat(error(retirar)).isEqualTo("recibos_con_movimientos");
            assertThat(error(tesoreroA.hacerConCsrf(delete(BASE + "/" + cuota + "/hermanos/" + uno))))
                    .isEqualTo("recibos_con_movimientos");
            assertThat(recibosDe(entidadA)).isEqualTo(1);
        } finally {
            jdbc.update("UPDATE recibo SET estado = 'PENDIENTE', importe_cobrado = 0 WHERE entidad_id = ?", entidadA);
        }
    }

    // --- Estados y validación ---------------------------------------------------------------------

    @Test
    void unaCuotaEmitidaSoloCambiaSuDescripcionYNoSeBorra() throws Exception {
        crear(tesoreroA, "Uno");
        String cuota = nueva(tesoreroA, "Cuota", "12.00", 1, "TODOS", "", "");
        emitir(tesoreroA, cuota);
        long version = ((Number) JsonPath.read(cuerpo(tesoreroA.hacer(get(BASE + "/" + cuota))), "$.version")).longValue();

        assertThat(error(tesoreroA.hacerConCsrf(json(put(BASE + "/" + cuota),
                cuerpoCuota("Cuota", "99.00", 1, "TODOS", "", "", version, "x"))))).isEqualTo("cuota_emitida");
        MvcResult nota = tesoreroA.hacerConCsrf(json(put(BASE + "/" + cuota),
                cuerpoCuota("Cuota", "12.00", 1, "TODOS", "", "", version, "Nota interna")));
        assertThat(estado(nota)).as(cuerpo(nota)).isEqualTo(200);
        assertThat(JsonPath.<String>read(cuerpo(nota), "$.descripcion")).isEqualTo("Nota interna");
        MvcResult borrar = tesoreroA.hacerConCsrf(delete(BASE + "/" + cuota));
        assertThat(estado(borrar)).isEqualTo(409);
        assertThat(error(borrar)).isEqualTo("cuota_emitida");
    }

    @Test
    void unBorradorSeEditaSeBorraYUnaVersionVieja000Da409() throws Exception {
        String cuota = nueva(tesoreroA, "Borrador", "12.00", 1, "TODOS", "", "");
        long version = ((Number) JsonPath.read(cuerpo(tesoreroA.hacer(get(BASE + "/" + cuota))), "$.version")).longValue();
        MvcResult editado = tesoreroA.hacerConCsrf(json(put(BASE + "/" + cuota),
                cuerpoCuota("Nuevo", "20.00", 2, "TODOS", "", "", version, null)));
        assertThat(estado(editado)).as(cuerpo(editado)).isEqualTo(200);
        assertThat(JsonPath.<String>read(cuerpo(editado), "$.cuota.concepto")).isEqualTo("Nuevo");
        assertThat(estado(tesoreroA.hacerConCsrf(json(put(BASE + "/" + cuota),
                cuerpoCuota("Otra vez", "20.00", 2, "TODOS", "", "", version, null))))).isEqualTo(409);
        assertThat(estado(tesoreroA.hacerConCsrf(delete(BASE + "/" + cuota)))).isEqualTo(204);
        assertThat(estado(tesoreroA.hacer(get(BASE + "/" + cuota)))).isEqualTo(404);
    }

    @Test
    void validacionesDeImporteSeleccionYPeriodo() throws Exception {
        String hermano = crear(tesoreroA, "Uno");
        assertThat(estado(crearCuota(tesoreroA, "Cero", "0.00", 1, "TODOS", "", "", FECHA))).isEqualTo(422);
        assertThat(estado(crearCuota(tesoreroA, "Mucho", "10000.00", 1, "TODOS", "", "", FECHA))).isEqualTo(422);
        assertThat(estado(crearCuota(tesoreroA, "Céntimos", "1.005", 1, "TODOS", "", "", FECHA))).isEqualTo(422);
        assertThat(estado(crearCuota(tesoreroA, "Sin categorías", "5.00", 1, "CATEGORIAS", "", "", FECHA)))
                .isEqualTo(422);
        assertThat(estado(crearCuota(tesoreroA, "Sin hermanos", "5.00", 1, "HERMANOS", "", "", FECHA))).isEqualTo(422);
        assertThat(estado(crearCuota(tesoreroA, "Plazos", "5.00", 13, "TODOS", "", "", FECHA))).isEqualTo(422);
        // Regresión (estabilización E6): 0,05 € en 12 plazos dejaba plazos de 0,00 € y un error 500.
        MvcResult pocos = crearCuota(tesoreroA, "Pocos céntimos", "0.05", 12, "TODOS", "", "", FECHA);
        assertThat(estado(pocos)).isEqualTo(422);
        assertThat(error(pocos)).isEqualTo("validacion");
        assertThat(estado(crearCuota(tesoreroA, "Justo", "0.12", 12, "TODOS", "", "", FECHA))).isEqualTo(201);
        MvcResult lejos = crearCuota(tesoreroA, "Lejos", "5.00", 1, "TODOS", "", "", (EJERCICIO + 5) + "-01-01");
        assertThat(estado(lejos)).isEqualTo(400);
        assertThat(error(lejos)).isEqualTo("periodo_no_valido");
        assertThat(error(crearCuota(tesoreroA, "Hermano raro", "5.00", 1, "HERMANOS", "",
                ", \"hermanos\": [\"" + UUID.randomUUID() + "\"]", FECHA))).isEqualTo("hermano_no_encontrado");
        assertThat(hermano).isNotNull();
    }

    @Test
    void emitirSinNadieDeAltaDaSeleccionVacia() throws Exception {
        String cuota = nueva(tesoreroA, "Vacía", "5.00", 1, "TODOS", "", "");
        MvcResult r = tesoreroA.hacerConCsrf(post(BASE + "/" + cuota + "/emision"));
        assertThat(estado(r)).isEqualTo(422);
        assertThat(error(r)).isEqualTo("seleccion_vacia");
    }

    // --- Convivencia con los recibos ordinarios --------------------------------------------------

    @Test
    void deshacerLaGeneracionOrdinariaNoTocaLosExtraordinarios() throws Exception {
        crear(tesoreroA, "Uno");
        MvcResult importes = tesoreroA.hacerConCsrf(json(put("/api/tesoreria/cuotas/" + EJERCICIO + "/importes"), """
                {"importes": [{"categoriaId": "%s", "importe": 100}, {"categoriaId": "%s", "importe": 60},
                              {"categoriaId": "%s", "importe": 0}]}"""
                .formatted(categoria(tesoreroA, "Adulto"), categoria(tesoreroA, "Menor"),
                        categoria(tesoreroA, "Jubilado"))));
        assertThat(estado(importes)).as(cuerpo(importes)).isEqualTo(200);
        emitir(tesoreroA, nueva(tesoreroA, "Extra", "5.00", 1, "TODOS", "", ""));
        assertThat(estado(tesoreroA.hacerConCsrf(json(post("/api/tesoreria/recibos/generacion"),
                "{\"ejercicio\": %d, \"hastaMes\": 12}".formatted(EJERCICIO))))).isEqualTo(200);
        assertThat(recibosDe(entidadA)).isEqualTo(2);

        assertThat(estado(tesoreroA.hacerConCsrf(delete("/api/tesoreria/recibos/generacion/ultima")))).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recibo WHERE entidad_id = ? AND tipo = 'EXTRAORDINARIA'",
                Long.class, entidadA)).isEqualTo(1);
        // Y el ejercicio con solo un extraordinario no cuenta como «ya tiene recibos ordinarios».
        MvcResult cuotas = tesoreroA.hacer(get("/api/tesoreria/cuotas"));
        assertThat((Boolean) JsonPath.read(cuerpo(cuotas), "$.conRecibos")).isFalse();
    }

    @Test
    void elListadoDeRecibosFiltraPorTipoYPorCuota() throws Exception {
        crear(tesoreroA, "Uno");
        String cuota = nueva(tesoreroA, "Extra", "5.00", 1, "TODOS", "", "");
        emitir(tesoreroA, cuota);
        String ordinarios = cuerpo(tesoreroA.hacer(get("/api/tesoreria/recibos?ejercicio=" + EJERCICIO
                + "&tipo=ORDINARIA")));
        assertThat((Integer) JsonPath.read(ordinarios, "$.total")).isZero();
        String extra = cuerpo(tesoreroA.hacer(get("/api/tesoreria/recibos?tipo=EXTRAORDINARIA&extraordinaria=" + cuota)));
        assertThat((Integer) JsonPath.read(extra, "$.total")).isEqualTo(1);
        assertThat(JsonPath.<String>read(extra, "$.elementos[0].tipo")).isEqualTo("EXTRAORDINARIA");
        assertThat(estado(tesoreroA.hacer(get("/api/tesoreria/recibos?tipo=OTRO")))).isEqualTo(400);
    }

    @Test
    void elBuscadorDevuelveSoloHermanosDeAltaDeLaEntidad() throws Exception {
        crear(tesoreroA, "Zacarías");
        String baja = crear(tesoreroA, "Zenobia");
        tesoreroA.hacerConCsrf(json(post(HERMANOS + "/" + baja + "/baja"), "{\"motivo\": \"VOLUNTARIA\"}"));
        crear(tesoreroB, "Zoilo");
        String respuesta = cuerpo(tesoreroA.hacer(get(BASE + "/buscar-hermanos?texto=Z")));
        assertThat((List<Object>) JsonPath.read(respuesta, "$")).isEmpty();   // menos de 2 letras
        respuesta = cuerpo(tesoreroA.hacer(get(BASE + "/buscar-hermanos?texto=Za")));
        assertThat((List<String>) JsonPath.read(respuesta, "$[*].nombre")).hasSize(1);
        assertThat((List<Object>) JsonPath.read(cuerpo(tesoreroA.hacer(get(BASE + "/buscar-hermanos?texto=Ze"))), "$"))
                .isEmpty();
        assertThat((List<Object>) JsonPath.read(cuerpo(tesoreroA.hacer(get(BASE + "/buscar-hermanos?texto=Zo"))), "$"))
                .isEmpty();
    }

    // --- Autorización ----------------------------------------------------------------------------

    @Test
    void conPermisoDeSoloVerSeConsultaPeroNoSeCreaNiSeEmite() throws Exception {
        Navegador lector = personaCon(entidadA, "TESORERIA:VER");
        Navegador sinPermiso = personaCon(entidadA, "CENSO:VER");
        String hermano = crear(tesoreroA, "Uno");
        String cuota = nueva(tesoreroA, "Cuota", "5.00", 1, "TODOS", "", "");

        assertThat(estado(lector.hacer(get(BASE)))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(BASE + "/" + cuota)))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(BASE + "/" + cuota + "/vista-previa")))).isEqualTo(403);
        assertThat(estado(crearCuota(lector, "Intento", "5.00", 1, "TODOS", "", "", FECHA))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(post(BASE + "/" + cuota + "/emision")))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(delete(BASE + "/" + cuota)))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(delete(BASE + "/" + cuota + "/emision")))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(post(BASE + "/" + cuota + "/hermanos"),
                "{\"hermanos\": [\"" + hermano + "\"]}")))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(delete(BASE + "/" + cuota + "/hermanos/" + hermano)))).isEqualTo(403);
        assertThat(estado(sinPermiso.hacer(get(BASE)))).isEqualTo(403);
    }

    // --- Acceso cruzado ----------------------------------------------------------------------------

    @Test
    void laOtraEntidadNoVeNiTocaNiAsignaHermanosAjenos() throws Exception {
        String hermanoA = crear(tesoreroA, "Uno");
        String cuota = nueva(tesoreroA, "Cuota", "5.00", 1, "TODOS", "", "");
        emitir(tesoreroA, cuota);

        assertThat((Integer) JsonPath.read(cuerpo(tesoreroB.hacer(get(BASE))), "$.total")).isZero();
        assertThat(estado(tesoreroB.hacer(get(BASE + "/" + cuota)))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacer(get(BASE + "/" + cuota + "/vista-previa")))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(post(BASE + "/" + cuota + "/emision")))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(delete(BASE + "/" + cuota + "/emision")))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(delete(BASE + "/" + cuota)))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(delete(BASE + "/" + cuota + "/hermanos/" + hermanoA)))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(json(post(BASE + "/" + cuota + "/hermanos"),
                "{\"hermanos\": [\"" + hermanoA + "\"]}")))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(json(put(BASE + "/" + cuota),
                cuerpoCuota("Robada", "5.00", 1, "TODOS", "", "", 0L, null))))).isEqualTo(404);
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroB.hacer(get("/api/tesoreria/recibos"))), "$.total")).isZero();
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroB.hacer(get("/api/tesoreria/recibos?extraordinaria=" + cuota))),
                "$.total")).isZero();

        // Un hermano o una categoría de A no se pueden meter en una cuota de B.
        String cuotaB = nueva(tesoreroB, "De B", "5.00", 1, "TODOS", "", "");
        crear(tesoreroB, "Propio");
        emitir(tesoreroB, cuotaB);
        assertThat(error(tesoreroB.hacerConCsrf(json(post(BASE + "/" + cuotaB + "/hermanos"),
                "{\"hermanos\": [\"" + hermanoA + "\"]}")))).isEqualTo("hermano_no_encontrado");
        assertThat(error(crearCuota(tesoreroB, "Mala", "5.00", 1, "HERMANOS", "",
                ", \"hermanos\": [\"" + hermanoA + "\"]", FECHA))).isEqualTo("hermano_no_encontrado");
        assertThat(error(crearCuota(tesoreroB, "Mala", "5.00", 1, "CATEGORIAS",
                ", \"categorias\": [\"" + categoria(tesoreroA, "Adulto") + "\"]", "", FECHA)))
                .isEqualTo("categoria_no_encontrada");
        assertThat(recibosDe(entidadB)).isEqualTo(1);
        assertThat(recibosDe(entidadA)).isEqualTo(1);
    }

    // --- Migración -------------------------------------------------------------------------------

    @Test
    void laBaseDeDatosRechazaRecibosIncoherentesYDuplicados() throws Exception {
        String hermano = crear(tesoreroA, "Uno");
        String cuota = nueva(tesoreroA, "Cuota", "5.00", 1, "TODOS", "", "");
        emitir(tesoreroA, cuota);
        UUID usuario = jdbc.queryForObject("SELECT id FROM usuario LIMIT 1", UUID.class);
        UUID h = UUID.fromString(hermano);
        UUID c = UUID.fromString(cuota);

        // Extraordinario sin cuota, ordinario con cuota y duplicado de (cuota, hermano, plazo).
        assertThatThrownBy(() -> insertarExtra(null, h, 1, 900, usuario)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertarExtra(c, h, 1, 901, usuario)).isInstanceOf(DataIntegrityViolationException.class);
        // Una cuota de A no admite un recibo de B apuntando a ella (clave foránea compuesta).
        UUID hermanoB = UUID.fromString(crear(tesoreroB, "DeB"));
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO recibo (id, entidad_id, ejercicio, numero, tipo, cuota_extraordinaria_id, hermano_id,
                    pagador_id, plazo, plazos, mes_inicio, fecha_inicio, fecha_fin, concepto, importe, forma_pago, creado_por)
                VALUES (?, ?, ?, 902, 'EXTRAORDINARIA', ?, ?, ?, 1, 1, 1, ?, ?, 'x', 1, 'VENTANILLA', ?)""",
                UUID.randomUUID(), entidadB, EJERCICIO, c, hermanoB, hermanoB, LocalDate.now(), LocalDate.now(), usuario))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO cuota_extraordinaria (id, entidad_id, concepto, importe, fecha_cargo, alcance, creado_por)
                VALUES (?, ?, 'x', 0, ?, 'TODOS', ?)""", UUID.randomUUID(), entidadA, LocalDate.now(), usuario))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private void insertarExtra(UUID cuota, UUID hermano, int plazo, int numero, UUID usuario) {
        jdbc.update("""
                INSERT INTO recibo (id, entidad_id, ejercicio, numero, tipo, cuota_extraordinaria_id, hermano_id,
                    pagador_id, plazo, plazos, mes_inicio, fecha_inicio, fecha_fin, concepto, importe, forma_pago, creado_por)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, 1, ?, ?, 'x', 1, 'VENTANILLA', ?)""",
                UUID.randomUUID(), entidadA, EJERCICIO, numero, cuota == null ? "EXTRAORDINARIA" : "EXTRAORDINARIA", cuota,
                hermano, hermano, plazo, LocalDate.now(), LocalDate.now(), usuario);
    }

    // --- Utilidades ----------------------------------------------------------------------------

    private record ResumenJson(int hermanos, int recibos, int yaExistian) {
    }

    private ResumenJson emitir(Navegador n, String cuota) throws Exception {
        MvcResult r = peticionEmitir(n, cuota);
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        String c = cuerpo(r);
        return new ResumenJson(JsonPath.read(c, "$.hermanos"), JsonPath.read(c, "$.recibos"),
                JsonPath.read(c, "$.yaExistian"));
    }

    private MvcResult peticionEmitir(Navegador n, String cuota) throws Exception {
        return n.hacerConCsrf(post(BASE + "/" + cuota + "/emision"));
    }

    private String nueva(Navegador n, String concepto, String importe, int plazos, String alcance, String categorias,
            String hermanos) throws Exception {
        MvcResult r = crearCuota(n, concepto, importe, plazos, alcance, categorias, hermanos, FECHA);
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.cuota.id");
    }

    private MvcResult crearCuota(Navegador n, String concepto, String importe, int plazos, String alcance,
            String categorias, String hermanos, String fecha) throws Exception {
        return n.hacerConCsrf(json(post(BASE), cuerpoCuota(concepto, importe, plazos, alcance, categorias, hermanos,
                null, null).replace(FECHA, fecha)));
    }

    private static String cuerpoCuota(String concepto, String importe, int plazos, String alcance, String categorias,
            String hermanos, Long version, String descripcion) {
        return """
                {"concepto": "%s", "importe": %s, "fechaCargo": "%s", "plazos": %d, "alcance": "%s"%s%s%s%s}"""
                .formatted(concepto, importe, FECHA, plazos, alcance, categorias, hermanos,
                        version == null ? "" : ", \"version\": " + version,
                        descripcion == null ? "" : ", \"descripcion\": \"" + descripcion + "\"");
    }

    private List<UUID> hermanosConRecibo(String cuota) {
        return jdbc.queryForList("SELECT hermano_id FROM recibo WHERE cuota_extraordinaria_id = ?", UUID.class,
                UUID.fromString(cuota));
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

    private String crear(Navegador n, String nombre) throws Exception {
        return crearConCategoria(n, nombre, null);
    }

    private String crearConCategoria(Navegador n, String nombre, String categoria) throws Exception {
        String cat = categoria == null ? "" : ", \"categoriaId\": \"" + categoria + "\"";
        MvcResult r = n.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba", "fechaAlta": "2020-01-10"%s}""".formatted(nombre, cat)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
    }

    private String crearConIban(Navegador n, String nombre, String iban) throws Exception {
        MvcResult r = n.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba", "fechaAlta": "2020-01-10", "iban": "%s"}""".formatted(nombre, iban)));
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
