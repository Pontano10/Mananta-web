package es.mananta.tesoreria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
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

/** Cobro por asistencia a actos (S49): cuotas extraordinarias con los presentes de una convocatoria. */
class CobroAsistenciaIT extends PruebaAccesoCruzado {

    private static final String BASE = "/api/tesoreria/extraordinarias";
    private static final String HERMANOS = "/api/censo/hermanos";
    private static final String CATEGORIAS = "/api/censo/categorias";
    private static final String FECHA = LocalDate.now(ZoneId.of("Europe/Madrid")).getYear() + "-06-15";

    private Navegador tesoreroA;
    private Navegador tesoreroB;

    @BeforeEach
    void tesoreros() throws Exception {
        AUTH.olvidarFallos();
        tesoreroA = personaCon(entidadA, "TESORERIA:EDITAR", "CENSO:EDITAR");
        tesoreroB = personaCon(entidadB, "TESORERIA:EDITAR", "CENSO:EDITAR");
    }

    // --- Selección -------------------------------------------------------------------------------

    @Test
    void seCobraSoloALosPresentesConFichaDeAltaYDeLasCategoriasElegidas() throws Exception {
        String menor = categoria(tesoreroA, "Menor");
        String adulto = crear(tesoreroA, "Adulto", null);
        String nino = crear(tesoreroA, "Nino", menor);
        String baja = crear(tesoreroA, "Baja", null);
        String ausente = crear(tesoreroA, "Ausente", null);
        String inscrito = crear(tesoreroA, "Inscrito", null);
        assertThat(estado(tesoreroA.hacerConCsrf(json(post(HERMANOS + "/" + baja + "/baja"),
                "{\"motivo\": \"VOLUNTARIA\"}")))).isEqualTo(200);
        UUID conv = convocatoria(entidadA, "Comida de convivencia", "CELEBRADA");
        convocado(entidadA, conv, adulto, "PRESENTE", null);
        convocado(entidadA, conv, nino, "PRESENTE", null);
        convocado(entidadA, conv, baja, "PRESENTE", null);
        convocado(entidadA, conv, ausente, "AUSENTE", null);
        // Dijo «Asistiré» pero no vino: no paga.
        convocado(entidadA, conv, inscrito, "EXCUSADO", "SI");
        convocadoSinFicha(entidadA, conv);

        String todos = nueva(tesoreroA, "Comida", conv, "");
        MvcResult vista = tesoreroA.hacer(get(BASE + "/" + todos));
        assertThat((Integer) JsonPath.read(cuerpo(vista), "$.asistencia.presentes")).isEqualTo(3);
        assertThat((Integer) JsonPath.read(cuerpo(vista), "$.asistencia.sinFicha")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(cuerpo(vista), "$.asistencia.deBaja")).isEqualTo(1);
        assertThat((Boolean) JsonPath.read(cuerpo(vista), "$.asistencia.celebrada")).isTrue();
        assertThat((String) JsonPath.read(cuerpo(vista), "$.asistencia.titulo")).isEqualTo("Comida de convivencia");
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroA.hacer(get(BASE + "/" + todos + "/vista-previa"))),
                "$.recibos")).isEqualTo(2);
        assertThat(emitir(tesoreroA, todos)).isEqualTo(2);
        assertThat(hermanosConRecibo(todos)).containsExactlyInAnyOrder(UUID.fromString(adulto), UUID.fromString(nino));

        String soloMenores = nueva(tesoreroA, "Comida menores", conv, ", \"categorias\": [\"" + menor + "\"]");
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroA.hacer(get(BASE + "/" + soloMenores))),
                "$.asistencia.otraCategoria")).isEqualTo(1);
        assertThat(emitir(tesoreroA, soloMenores)).isEqualTo(1);
        assertThat(hermanosConRecibo(soloMenores)).containsExactly(UUID.fromString(nino));
        assertThat(jdbc.queryForObject("SELECT concepto FROM recibo WHERE cuota_extraordinaria_id = ? LIMIT 1",
                String.class, UUID.fromString(todos))).isEqualTo("Comida");
    }

    @Test
    void sinPresentesQueCobrarDaSeleccionVacia() throws Exception {
        String ausente = crear(tesoreroA, "Ausente", null);
        UUID conv = convocatoria(entidadA, "Cena", "CELEBRADA");
        convocado(entidadA, conv, ausente, "AUSENTE", null);
        String cuota = nueva(tesoreroA, "Cena", conv, "");
        assertThat(error(tesoreroA.hacerConCsrf(post(BASE + "/" + cuota + "/emision")))).isEqualTo("seleccion_vacia");
    }

    // --- Estados y corrección de la lista --------------------------------------------------------

    @Test
    void conLaAsistenciaAbiertaNoSeEmiteYLosQueFaltanSeAnadenSinDuplicar() throws Exception {
        String uno = crear(tesoreroA, "Uno", null);
        String dos = crear(tesoreroA, "Dos", null);
        UUID conv = convocatoria(entidadA, "Comida", "CONVOCADA");
        convocado(entidadA, conv, uno, "PRESENTE", null);
        UUID convocadoDos = convocado(entidadA, conv, dos, "AUSENTE", null);
        String cuota = nueva(tesoreroA, "Comida", conv, "");

        MvcResult abierta = tesoreroA.hacerConCsrf(post(BASE + "/" + cuota + "/emision"));
        assertThat(estado(abierta)).isEqualTo(409);
        assertThat(error(abierta)).isEqualTo("asistencia_abierta");

        celebrar(conv);
        assertThat(emitir(tesoreroA, cuota)).isEqualTo(1);
        MvcResult sinFaltantes = tesoreroA.hacerConCsrf(post(BASE + "/" + cuota + "/asistentes"));
        assertThat((Integer) JsonPath.read(cuerpo(sinFaltantes), "$.recibos")).isZero();

        // Secretaría reabre, corrige la lista y la vuelve a cerrar.
        jdbc.update("UPDATE convocatoria SET estado = 'CONVOCADA', celebrada_en = NULL WHERE id = ?", conv);
        jdbc.update("UPDATE convocatoria_convocado SET asistencia = 'PRESENTE' WHERE id = ?", convocadoDos);
        assertThat(error(tesoreroA.hacerConCsrf(post(BASE + "/" + cuota + "/asistentes"))))
                .isEqualTo("asistencia_abierta");
        celebrar(conv);
        List<String> faltan = JsonPath.read(cuerpo(tesoreroA.hacer(get(BASE + "/" + cuota))), "$.asistencia.faltantes[*].id");
        assertThat(faltan).containsExactly(dos);

        MvcResult anadidos = tesoreroA.hacerConCsrf(post(BASE + "/" + cuota + "/asistentes"));
        assertThat(estado(anadidos)).as(cuerpo(anadidos)).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(anadidos), "$.recibos")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroA.hacerConCsrf(post(BASE + "/" + cuota + "/asistentes"))),
                "$.recibos")).isZero();
        assertThat(hermanosConRecibo(cuota)).containsExactlyInAnyOrder(UUID.fromString(uno), UUID.fromString(dos));
        assertThat((List<?>) JsonPath.read(cuerpo(tesoreroA.hacer(get(BASE + "/" + cuota))), "$.asistencia.faltantes"))
                .isEmpty();
    }

    @Test
    void quienPagoEnManoSeApuntaDeUnaVezAunqueTenganPagadoresDistintos() throws Exception {
        String madre = crear(tesoreroA, "Madre", null);
        String hijo = crear(tesoreroA, "Hijo", null);
        String otro = crear(tesoreroA, "Otro", null);
        tesoreroA.hacerConCsrf(json(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put(HERMANOS + "/" + hijo), """
                {"nombre": "Hijo", "apellido1": "Prueba", "fechaAlta": "2020-01-10", "pagadorId": "%s"}"""
                .formatted(madre)));
        UUID conv = convocatoria(entidadA, "Comida", "CELEBRADA");
        for (String h : List.of(madre, hijo, otro)) {
            convocado(entidadA, conv, h, "PRESENTE", null);
        }
        String cuota = nueva(tesoreroA, "Comida", conv, "");
        emitir(tesoreroA, cuota);
        String cuerpoCobro = """
                {"hermanos": ["%s", "%s"], "medio": "EFECTIVO", "nota": "Pagado en la comida"}""".formatted(hijo, otro);

        MvcResult r = tesoreroA.hacerConCsrf(json(post(BASE + "/" + cuota + "/cobros"), cuerpoCobro));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(r), "$.recibos")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(cuerpo(tesoreroA.hacerConCsrf(json(post(BASE + "/" + cuota + "/cobros"),
                cuerpoCobro))), "$.recibos")).isZero();
        assertThat(jdbc.queryForList("SELECT hermano_id FROM recibo WHERE cuota_extraordinaria_id = ? AND estado = 'COBRADO'",
                UUID.class, UUID.fromString(cuota))).containsExactlyInAnyOrder(UUID.fromString(hijo), UUID.fromString(otro));
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM cobro c JOIN recibo r ON r.id = c.recibo_id
                 WHERE r.cuota_extraordinaria_id = ? AND c.medio = 'EFECTIVO'""", Long.class, UUID.fromString(cuota)))
                .isEqualTo(2);
        List<String> cobrados = JsonPath.read(cuerpo(tesoreroA.hacer(get(BASE + "/" + cuota))), "$.asistencia.cobrados[*]");
        assertThat(cobrados).containsExactlyInAnyOrder(hijo, otro);

        String ajeno = crear(tesoreroA, "Ajeno", null);
        assertThat(error(tesoreroA.hacerConCsrf(json(post(BASE + "/" + cuota + "/cobros"), """
                {"hermanos": ["%s"], "medio": "EFECTIVO"}""".formatted(ajeno))))).isEqualTo("hermano_no_encontrado");
        assertThat(estado(tesoreroB.hacerConCsrf(json(post(BASE + "/" + cuota + "/cobros"), cuerpoCobro)))).isEqualTo(404);
        Navegador lector = personaCon(entidadA, "TESORERIA:VER");
        assertThat(estado(lector.hacerConCsrf(json(post(BASE + "/" + cuota + "/cobros"), cuerpoCobro)))).isEqualTo(403);
    }

    @Test
    void anadirLosQueFaltanSoloValeEnCuotasPorAsistenciaEmitidas() throws Exception {

        crear(tesoreroA, "Uno", null);
        UUID conv = convocatoria(entidadA, "Comida", "CELEBRADA");
        String borrador = nueva(tesoreroA, "Comida", conv, "");
        assertThat(estado(tesoreroA.hacerConCsrf(post(BASE + "/" + borrador + "/asistentes")))).isEqualTo(409);
        MvcResult r = tesoreroA.hacerConCsrf(json(post(BASE), """
                {"concepto": "Todos", "importe": 5, "fechaCargo": "%s", "alcance": "TODOS"}""".formatted(FECHA)));
        String todos = JsonPath.read(cuerpo(r), "$.cuota.id");
        assertThat(estado(tesoreroA.hacerConCsrf(post(BASE + "/" + todos + "/asistentes")))).isEqualTo(409);
    }

    @Test
    void convocatoriaObligatoriaYNoCanceladaNiEnBorrador() throws Exception {
        assertThat(error(crearCuota(tesoreroA, "Sin", null, ""))).isEqualTo("validacion");
        UUID cancelada = convocatoria(entidadA, "Cancelada", "CANCELADA");
        assertThat(error(crearCuota(tesoreroA, "Cancelada", cancelada, ""))).isEqualTo("convocatoria_no_encontrada");
        UUID borrador = convocatoria(entidadA, "Borrador", "BORRADOR");
        assertThat(error(crearCuota(tesoreroA, "Borrador", borrador, ""))).isEqualTo("convocatoria_no_encontrada");
        assertThat(error(crearCuota(tesoreroA, "Inventada", UUID.randomUUID(), "")))
                .isEqualTo("convocatoria_no_encontrada");
    }

    @Test
    void laListaDeConvocatoriasTraeSoloLasCelebradasConSusCuotas() throws Exception {
        UUID celebrada = convocatoria(entidadA, "Celebrada", "CELEBRADA");
        convocatoria(entidadA, "Convocada", "CONVOCADA");
        convocatoria(entidadB, "De B", "CELEBRADA");
        nueva(tesoreroA, "Comida", celebrada, "");

        MvcResult r = tesoreroA.hacer(get(BASE + "/convocatorias"));
        assertThat(estado(r)).isEqualTo(200);
        List<String> titulos = JsonPath.read(cuerpo(r), "$.elementos[*].titulo");
        assertThat(titulos).containsExactly("Celebrada");
        assertThat((Integer) JsonPath.read(cuerpo(r), "$.elementos[0].cuotas")).isEqualTo(1);
    }

    // --- Autorización y acceso cruzado -------------------------------------------------------------

    @Test
    void sinEditarEnTesoreriaNoSeCobraLaAsistencia() throws Exception {
        UUID conv = convocatoria(entidadA, "Comida", "CELEBRADA");
        String cuota = nueva(tesoreroA, "Comida", conv, "");
        Navegador lector = personaCon(entidadA, "TESORERIA:VER");
        Navegador secretario = personaCon(entidadA, "SECRETARIA:EDITAR");

        assertThat(estado(lector.hacer(get(BASE + "/" + cuota)))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(BASE + "/convocatorias")))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(post(BASE + "/" + cuota + "/asistentes")))).isEqualTo(403);
        assertThat(estado(crearCuota(lector, "Otra", conv, ""))).isEqualTo(403);
        assertThat(estado(secretario.hacer(get(BASE + "/convocatorias")))).isEqualTo(403);
        assertThat(estado(crearCuota(secretario, "Otra", conv, ""))).isEqualTo(403);
    }

    @Test
    void laOtraEntidadNoUsaConvocatoriasAjenasNiTocaLasCuotas() throws Exception {
        String hermanoB = crear(tesoreroB, "DeB", null);
        UUID convB = convocatoria(entidadB, "Comida de B", "CELEBRADA");
        convocado(entidadB, convB, hermanoB, "PRESENTE", null);
        UUID convA = convocatoria(entidadA, "Comida de A", "CELEBRADA");
        String cuotaA = nueva(tesoreroA, "Comida", convA, "");

        MvcResult ajena = crearCuota(tesoreroA, "Ajena", convB, "");
        assertThat(estado(ajena)).isEqualTo(422);
        assertThat(error(ajena)).isEqualTo("convocatoria_no_encontrada");
        assertThat(estado(tesoreroB.hacer(get(BASE + "/" + cuotaA)))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(post(BASE + "/" + cuotaA + "/emision")))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(post(BASE + "/" + cuotaA + "/asistentes")))).isEqualTo(404);
        List<String> titulosB = JsonPath.read(cuerpo(tesoreroB.hacer(get(BASE + "/convocatorias"))), "$.elementos[*].titulo");
        assertThat(titulosB).containsExactly("Comida de B");
    }

    @Test
    void laBaseDeDatosExigeLaConvocatoriaYQueSeaDeLaMismaEntidad() {
        UUID usuario = jdbc.queryForObject("SELECT id FROM usuario LIMIT 1", UUID.class);
        UUID convB = convocatoria(entidadB, "De B", "CELEBRADA");
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO cuota_extraordinaria (id, entidad_id, concepto, importe, fecha_cargo, alcance, creado_por)
                VALUES (?, ?, 'x', 1, ?, 'ASISTENTES', ?)""", UUID.randomUUID(), entidadA, LocalDate.now(), usuario))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO cuota_extraordinaria (id, entidad_id, concepto, importe, fecha_cargo, alcance,
                    convocatoria_id, creado_por)
                VALUES (?, ?, 'x', 1, ?, 'ASISTENTES', ?, ?)""", UUID.randomUUID(), entidadA, LocalDate.now(), convB,
                usuario)).isInstanceOf(DataIntegrityViolationException.class);
        UUID convA = convocatoria(entidadA, "De A", "CELEBRADA");
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO cuota_extraordinaria (id, entidad_id, concepto, importe, fecha_cargo, alcance,
                    convocatoria_id, creado_por)
                VALUES (?, ?, 'x', 1, ?, 'TODOS', ?, ?)""", UUID.randomUUID(), entidadA, LocalDate.now(), convA,
                usuario)).isInstanceOf(DataIntegrityViolationException.class);
    }

    // --- Utilidades ----------------------------------------------------------------------------

    private UUID convocatoria(UUID entidad, String titulo, String estado) {
        UUID usuario = jdbc.queryForObject("SELECT id FROM usuario LIMIT 1", UUID.class);
        UUID acto = UUID.randomUUID();
        jdbc.update("INSERT INTO tipo_acto (id, entidad_id, nombre, orden) VALUES (?, ?, ?, 0)", acto, entidad,
                "Acto " + acto.toString().substring(0, 8));
        UUID id = UUID.randomUUID();
        Instant primera = Instant.now().minus(1, ChronoUnit.DAYS);
        boolean convocada = !estado.equals("BORRADOR") && !estado.equals("CANCELADA");
        jdbc.update("""
                INSERT INTO convocatoria (id, entidad_id, tipo_acto_id, titulo, primera, destino, estado, convocada_en,
                    celebrada_en, creado_por, actualizado_por)
                VALUES (?, ?, ?, ?, ?, 'TODOS', ?, ?, ?, ?, ?)""", id, entidad, acto, titulo,
                java.sql.Timestamp.from(primera), estado, convocada ? java.sql.Timestamp.from(primera) : null,
                estado.equals("CELEBRADA") ? java.sql.Timestamp.from(Instant.now()) : null, usuario, usuario);
        return id;
    }

    private void celebrar(UUID convocatoria) {
        jdbc.update("UPDATE convocatoria SET estado = 'CELEBRADA', celebrada_en = now() WHERE id = ?", convocatoria);
    }

    private UUID convocado(UUID entidad, UUID convocatoria, String hermano, String asistencia, String confirmacion) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO convocatoria_convocado (id, entidad_id, convocatoria_id, hermano_id, nombre, asistencia,
                    confirmacion)
                VALUES (?, ?, ?, ?, 'Hermano de prueba', ?, ?)""", id, entidad, convocatoria, UUID.fromString(hermano),
                asistencia, confirmacion);
        return id;
    }

    private void convocadoSinFicha(UUID entidad, UUID convocatoria) {
        UUID usuario = jdbc.queryForObject("SELECT id FROM usuario LIMIT 1", UUID.class);
        jdbc.update("""
                INSERT INTO convocatoria_convocado (id, entidad_id, convocatoria_id, usuario_id, nombre, asistencia)
                VALUES (?, ?, ?, ?, 'Solo acceso', 'PRESENTE')""", UUID.randomUUID(), entidad, convocatoria, usuario);
    }

    private int emitir(Navegador n, String cuota) throws Exception {
        MvcResult r = n.hacerConCsrf(post(BASE + "/" + cuota + "/emision"));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        return JsonPath.read(cuerpo(r), "$.recibos");
    }

    private String nueva(Navegador n, String concepto, UUID convocatoria, String categorias) throws Exception {
        MvcResult r = crearCuota(n, concepto, convocatoria, categorias);
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.cuota.id");
    }

    private MvcResult crearCuota(Navegador n, String concepto, UUID convocatoria, String categorias) throws Exception {
        String conv = convocatoria == null ? "" : ", \"convocatoriaId\": \"" + convocatoria + "\"";
        return n.hacerConCsrf(json(post(BASE), """
                {"concepto": "%s", "importe": 20, "fechaCargo": "%s", "alcance": "ASISTENTES"%s%s}"""
                .formatted(concepto, FECHA, conv, categorias)));
    }

    private List<UUID> hermanosConRecibo(String cuota) {
        return jdbc.queryForList("SELECT hermano_id FROM recibo WHERE cuota_extraordinaria_id = ?", UUID.class,
                UUID.fromString(cuota));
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

    private String crear(Navegador n, String nombre, String categoria) throws Exception {
        String cat = categoria == null ? "" : ", \"categoriaId\": \"" + categoria + "\"";
        MvcResult r = n.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba", "fechaAlta": "2020-01-10"%s}""".formatted(nombre, cat)));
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
