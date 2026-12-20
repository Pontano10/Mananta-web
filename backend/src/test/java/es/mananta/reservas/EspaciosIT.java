package es.mananta.reservas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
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

/** Espacios reservables y franjas: alta, validaciones, permisos, módulo apagado y acceso cruzado (S36). */
class EspaciosIT extends PruebaAccesoCruzado {

    private static final String ESPACIOS = "/api/reservas/espacios";

    private Navegador gestorA;
    private Navegador gestorB;

    @BeforeEach
    void preparar() throws Exception {
        AUTH.olvidarFallos();
        activarReservas(entidadA);
        activarReservas(entidadB);
        gestorA = personaCon(entidadA, "RESERVAS:EDITAR");
        gestorB = personaCon(entidadB, "RESERVAS:EDITAR");
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void unCuartelConNormasYFranjasDeMananaTardeYPorHoras() throws Exception {
        String cuartel = crear(gestorA, espacio("Cuartel", "Sin fumar.\\r\\nDejarlo limpio.", 80, null, null));
        String detalle = cuerpo(gestorA.hacer(get(ESPACIOS + "/" + cuartel)));
        assertThat((String) JsonPath.read(detalle, "$.normas")).isEqualTo("Sin fumar.\nDejarlo limpio.");
        assertThat((Integer) JsonPath.read(detalle, "$.antelacionMinDias")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(detalle, "$.antelacionMaxDias")).isEqualTo(180);
        // La franja inicial: día completo, todos los días, gratis.
        assertThat((List<String>) JsonPath.read(detalle, "$.franjas[*].nombre")).containsExactly("Día completo");
        assertThat((List<Integer>) JsonPath.read(detalle, "$.franjas[0].dias")).containsExactly(1, 2, 3, 4, 5, 6, 7);
        assertThat((Object) JsonPath.read(detalle, "$.franjas[0].coste")).isNull();

        crearFranja(gestorA, cuartel, franja("Tarde", "MEDIO_DIA", "16:00", "21:00", null, null, "[5,6,7]", "20.00"));
        crearFranja(gestorA, cuartel, franja("Mañana", "MEDIO_DIA", "09:00", "14:00", null, null, "[6,7]", "20"));
        String horas = crearFranja(gestorA, cuartel,
                franja("Por horas", "HORAS", "10:00", "22:00", 1, 4, "[1,2,3,4,5]", "5.00"));

        detalle = cuerpo(gestorA.hacer(get(ESPACIOS + "/" + cuartel)));
        assertThat((List<String>) JsonPath.read(detalle, "$.franjas[*].nombre"))
                .containsExactly("Día completo", "Mañana", "Tarde", "Por horas");
        assertThat((List<Integer>) JsonPath.read(detalle, "$.franjas[3].dias")).containsExactly(1, 2, 3, 4, 5);
        assertThat((Double) JsonPath.read(detalle, "$.franjas[3].coste")).isEqualTo(5.0);
        assertThat((Integer) JsonPath.read(detalle, "$.franjas[3].duracionMaxHoras")).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT dias_semana FROM franja_espacio WHERE id = ?", Integer.class,
                UUID.fromString(horas))).isEqualTo(31);

        List<Integer> franjas = JsonPath.read(cuerpo(gestorA.hacer(get(ESPACIOS))), "$[*].numFranjas");
        assertThat(franjas).containsExactly(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE entidad_id = ? AND accion LIKE 'franja_espacio.%'",
                Long.class, entidadA)).isEqualTo(3L);
    }

    @Test
    void conElModuloApagadoLaApiNoExisteAunqueHayaPermiso() throws Exception {
        jdbc.update("DELETE FROM entidad_modulo WHERE entidad_id = ? AND modulo = 'RESERVAS'", entidadA);
        assertThat(estado(gestorA.hacer(get(ESPACIOS)))).isEqualTo(404);
        assertThat(estado(gestorA.hacerConCsrf(json(post(ESPACIOS), espacio("Sala", null, null, null, null)))))
                .isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM espacio WHERE entidad_id = ?", Long.class, entidadA))
                .isZero();
    }

    // --- Validaciones ----------------------------------------------------------------------------

    @Test
    void elNombreNoSeRepiteNiCambiandoMayusculas() throws Exception {
        String sala = crear(gestorA, espacio("Sala grande", null, null, null, null));
        crear(gestorA, espacio("Patio", null, null, null, null));
        assertThat(error(gestorA.hacerConCsrf(json(post(ESPACIOS), espacio("SALA GRANDE", null, null, null, null)))))
                .isEqualTo("nombre_repetido");
        // Otra entidad sí puede usar el mismo nombre.
        crear(gestorB, espacio("Sala grande", null, null, null, null));

        MvcResult renombrar = gestorA.hacerConCsrf(json(put(ESPACIOS + "/" + sala),
                conVersion(espacio("patio", null, null, null, null), 0)));
        assertThat(error(renombrar)).isEqualTo("nombre_repetido");

        crearFranja(gestorA, sala, franja("Tarde", "MEDIO_DIA", "16:00", "21:00", null, null, "[1]", null));
        MvcResult franja = gestorA.hacerConCsrf(json(post(ESPACIOS + "/" + sala + "/franjas"),
                franja("tarde", "MEDIO_DIA", "17:00", "21:00", null, null, "[2]", null)));
        assertThat(error(franja)).isEqualTo("nombre_repetido");
    }

    @Test
    void validaRangosHorasYDuraciones() throws Exception {
        assertThat(campo(gestorA.hacerConCsrf(json(post(ESPACIOS), espacio("A", null, 0, null, null))))).isEqualTo("aforo");
        assertThat(campo(gestorA.hacerConCsrf(json(post(ESPACIOS), espacio("B", null, null, 10, 5)))))
                .isEqualTo("antelacionMaxDias");
        assertThat(campo(gestorA.hacerConCsrf(json(post(ESPACIOS), espacio("C", null, null, 91, 100)))))
                .isEqualTo("antelacionMinDias");
        assertThat(campo(gestorA.hacerConCsrf(json(post(ESPACIOS), espacio(" ", null, null, null, null)))))
                .isEqualTo("nombre");

        String sala = crear(gestorA, espacio("Sala", null, null, null, null));
        String ruta = ESPACIOS + "/" + sala + "/franjas";
        record Caso(String cuerpo, String campo) {
        }
        for (Caso caso : List.of(
                new Caso(franja("F", "MEDIO_DIA", null, "14:00", null, null, "[1]", null), "horaInicio"),
                new Caso(franja("F", "MEDIO_DIA", "09:00", null, null, null, "[1]", null), "horaFin"),
                new Caso(franja("F", "MEDIO_DIA", "14:00", "09:00", null, null, "[1]", null), "horaFin"),
                new Caso(franja("F", "MEDIO_DIA", "09:10", "14:00", null, null, "[1]", null), "horaInicio"),
                new Caso(franja("F", "HORAS", "10:00", "12:00", 1, 3, "[1]", null), "duracionMaxHoras"),
                new Caso(franja("F", "HORAS", "10:00", "22:00", 3, 2, "[1]", null), "duracionMaxHoras"),
                new Caso(franja("F", "HORAS", "10:00", "22:00", 0, 2, "[1]", null), "duracionMinHoras"),
                new Caso(franja("F", "DIA_COMPLETO", null, null, null, null, "[]", null), "dias"),
                new Caso(franja("F", "DIA_COMPLETO", null, null, null, null, "[8]", null), "dias[0]"),
                new Caso(franja("F", "DIA_COMPLETO", null, null, null, null, "[1]", "0"), "coste"),
                new Caso(franja("F", "DIA_COMPLETO", null, null, null, null, "[1]", "100000"), "coste"),
                new Caso(franja("F", "DIA_COMPLETO", null, null, null, null, "[1]", "1.234"), "coste"))) {
            MvcResult resultado = gestorA.hacerConCsrf(json(post(ruta), caso.cuerpo()));
            assertThat(estado(resultado)).as(caso.cuerpo()).isEqualTo(422);
            assertThat(campo(resultado)).as(caso.cuerpo() + " " + cuerpo(resultado)).startsWith(caso.campo());
        }
        // Un día completo ignora las horas que lleguen; un medio día, las duraciones.
        String dia = crearFranja(gestorA, sala, franja("Fiesta", "DIA_COMPLETO", "10:00", "12:00", 1, 2, "[7,7]", null));
        String vista = cuerpo(gestorA.hacer(get(ESPACIOS + "/" + sala)));
        assertThat((List<Object>) JsonPath.read(vista, "$.franjas[?(@.id == '" + dia + "')].horaInicio"))
                .containsExactly((Object) null);
        assertThat((List<Object>) JsonPath.read(vista, "$.franjas[?(@.id == '" + dia + "')].duracionMaxHoras"))
                .containsExactly((Object) null);
        assertThat(jdbc.queryForObject("SELECT dias_semana FROM franja_espacio WHERE id = ?", Integer.class,
                UUID.fromString(dia))).isEqualTo(64);
    }

    @Test
    void limitesDeEspaciosYFranjas() throws Exception {
        for (int i = 0; i < EspaciosService.MAX_ESPACIOS; i++) {
            jdbc.update("INSERT INTO espacio (id, entidad_id, nombre) VALUES (?, ?, ?)", UUID.randomUUID(), entidadB,
                    "Sala " + i);
        }
        MvcResult lleno = gestorB.hacerConCsrf(json(post(ESPACIOS), espacio("Una más", null, null, null, null)));
        assertThat(estado(lleno)).isEqualTo(409);
        assertThat(error(lleno)).isEqualTo("limite_alcanzado");

        String sala = crear(gestorA, espacio("Sala", null, null, null, null));
        for (int i = 1; i < EspaciosService.MAX_FRANJAS; i++) {
            crearFranja(gestorA, sala, franja("Franja " + i, "DIA_COMPLETO", null, null, null, null, "[1]", null));
        }
        MvcResult llena = gestorA.hacerConCsrf(json(post(ESPACIOS + "/" + sala + "/franjas"),
                franja("Otra", "DIA_COMPLETO", null, null, null, null, "[1]", null)));
        assertThat(error(llena)).isEqualTo("limite_alcanzado");
    }

    // --- Estabilización E8 ------------------------------------------------------------------------

    @Test
    void conAltasSimultaneasNoSePasaDeLosLimites() throws Exception {
        for (int i = 0; i < EspaciosService.MAX_ESPACIOS - 1; i++) {
            jdbc.update("INSERT INTO espacio (id, entidad_id, nombre) VALUES (?, ?, ?)", UUID.randomUUID(), entidadB,
                    "Sala " + i);
        }
        Navegador otroB = personaCon(entidadB, "RESERVAS:EDITAR");
        assertThat(aLaVez(() -> gestorB.hacerConCsrf(json(post(ESPACIOS), espacio("Uno", null, null, null, null))),
                () -> otroB.hacerConCsrf(json(post(ESPACIOS), espacio("Dos", null, null, null, null)))))
                .containsExactlyInAnyOrder(201, 409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM espacio WHERE entidad_id = ?", Long.class, entidadB))
                .isEqualTo((long) EspaciosService.MAX_ESPACIOS);

        String sala = crear(gestorA, espacio("Sala", null, null, null, null));
        for (int i = 1; i < EspaciosService.MAX_FRANJAS - 1; i++) {
            crearFranja(gestorA, sala, franja("Franja " + i, "DIA_COMPLETO", null, null, null, null, "[1]", null));
        }
        Navegador otroA = personaCon(entidadA, "RESERVAS:EDITAR");
        assertThat(aLaVez(
                () -> gestorA.hacerConCsrf(json(post(ESPACIOS + "/" + sala + "/franjas"),
                        franja("X", "DIA_COMPLETO", null, null, null, null, "[1]", null))),
                () -> otroA.hacerConCsrf(json(post(ESPACIOS + "/" + sala + "/franjas"),
                        franja("Y", "DIA_COMPLETO", null, null, null, null, "[1]", null)))))
                .containsExactlyInAnyOrder(201, 409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM franja_espacio WHERE espacio_id = ?", Long.class,
                UUID.fromString(sala))).isEqualTo((long) EspaciosService.MAX_FRANJAS);
    }

    @Test
    void unNombreConSaltoDeLineaNoSeAdmite() throws Exception {
        MvcResult espacio = gestorA.hacerConCsrf(json(post(ESPACIOS), espacio("Sala\\nB", null, null, null, null)));
        assertThat(estado(espacio)).isEqualTo(422);
        assertThat(campo(espacio)).isEqualTo("nombre");
        String sala = crear(gestorA, espacio("Sala", null, null, null, null));
        MvcResult franja = gestorA.hacerConCsrf(json(post(ESPACIOS + "/" + sala + "/franjas"),
                franja("Tarde\\tB", "DIA_COMPLETO", null, null, null, null, "[1]", null)));
        assertThat(campo(franja)).isEqualTo("nombre");
    }

    @SafeVarargs
    private static List<Integer> aLaVez(Callable<MvcResult>... peticiones) throws Exception {
        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService hilos = Executors.newFixedThreadPool(peticiones.length);
        try {
            List<Future<MvcResult>> futuros = new ArrayList<>();
            for (Callable<MvcResult> p : peticiones) {
                futuros.add(hilos.submit(() -> {
                    salida.await();
                    return p.call();
                }));
            }
            salida.countDown();
            List<Integer> estados = new ArrayList<>();
            for (Future<MvcResult> f : futuros) {
                estados.add(estado(f.get()));
            }
            return estados;
        } finally {
            hilos.shutdownNow();
        }
    }

    @Test
    void cambiosConVersionArchivoYBorrado() throws Exception {
        String sala = crear(gestorA, espacio("Sala", null, null, null, null));
        MvcResult cambio = gestorA.hacerConCsrf(json(put(ESPACIOS + "/" + sala),
                conVersion(espacio("Salón", "Planta baja", 40, 0, 30), 0)));
        assertThat(estado(cambio)).as(cuerpo(cambio)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(cambio), "$.normas")).isEqualTo("Planta baja");
        assertThat((Integer) JsonPath.read(cuerpo(cambio), "$.antelacionMinDias")).isZero();
        MvcResult viejo = gestorA.hacerConCsrf(json(put(ESPACIOS + "/" + sala),
                conVersion(espacio("Otro", null, null, null, null), 0)));
        assertThat(estado(viejo)).isEqualTo(409);
        assertThat(error(viejo)).isEqualTo("conflicto");

        String franja = JsonPath.read(cuerpo(gestorA.hacer(get(ESPACIOS + "/" + sala))), "$.franjas[0].id");
        MvcResult cambioFranja = gestorA.hacerConCsrf(json(put(ESPACIOS + "/" + sala + "/franjas/" + franja),
                conVersion(franja("Mañana", "MEDIO_DIA", "09:00", "13:30", null, null, "[1,2]", "15.50"), 0)));
        assertThat(estado(cambioFranja)).as(cuerpo(cambioFranja)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(cambioFranja), "$.horaFin")).startsWith("13:30");
        assertThat(error(gestorA.hacerConCsrf(json(put(ESPACIOS + "/" + sala + "/franjas/" + franja),
                conVersion(franja("Mañana", "MEDIO_DIA", "09:00", "13:30", null, null, "[1]", null), 0)))))
                .isEqualTo("conflicto");

        assertThat(estado(gestorA.hacerConCsrf(post(ESPACIOS + "/" + sala + "/archivar")))).isEqualTo(200);
        assertThat((List<String>) JsonPath.read(cuerpo(gestorA.hacer(get(ESPACIOS))), "$[*].id")).doesNotContain(sala);
        assertThat((List<String>) JsonPath.read(cuerpo(gestorA.hacer(get(ESPACIOS).param("archivados", "true"))),
                "$[*].id")).contains(sala);
        assertThat(estado(gestorA.hacerConCsrf(post(ESPACIOS + "/" + sala + "/recuperar")))).isEqualTo(200);
        assertThat((List<String>) JsonPath.read(cuerpo(gestorA.hacer(get(ESPACIOS))), "$[*].id")).contains(sala);

        assertThat(estado(gestorA.hacerConCsrf(delete(ESPACIOS + "/" + sala + "/franjas/" + franja)))).isEqualTo(204);
        assertThat(estado(gestorA.hacerConCsrf(delete(ESPACIOS + "/" + sala)))).isEqualTo(204);
        assertThat(estado(gestorA.hacer(get(ESPACIOS + "/" + sala)))).isEqualTo(404);
    }

    // --- Acceso cruzado --------------------------------------------------------------------------

    @Test
    void losEspaciosYFranjasDeUnaEntidadNoSeVenNiSeTocanDesdeOtra() throws Exception {
        String salaA = crear(gestorA, espacio("Solo de A", null, null, null, null));
        String franjaA = JsonPath.read(cuerpo(gestorA.hacer(get(ESPACIOS + "/" + salaA))), "$.franjas[0].id");
        String salaB = crear(gestorB, espacio("De B", null, null, null, null));
        String cambio = conVersion(espacio("Cambiado", null, null, null, null), 0);
        String cambioFranja = conVersion(franja("Cambiada", "DIA_COMPLETO", null, null, null, null, "[1]", null), 0);

        for (MvcResult resultado : List.of(
                gestorB.hacer(get(ESPACIOS + "/" + salaA)),
                gestorB.hacerConCsrf(json(put(ESPACIOS + "/" + salaA), cambio)),
                gestorB.hacerConCsrf(post(ESPACIOS + "/" + salaA + "/archivar")),
                gestorB.hacerConCsrf(post(ESPACIOS + "/" + salaA + "/recuperar")),
                gestorB.hacerConCsrf(json(post(ESPACIOS + "/" + salaA + "/franjas"), cambioFranja)),
                gestorB.hacerConCsrf(json(put(ESPACIOS + "/" + salaA + "/franjas/" + franjaA), cambioFranja)),
                gestorB.hacerConCsrf(delete(ESPACIOS + "/" + salaA + "/franjas/" + franjaA)),
                // Con un espacio suyo y una franja de A, tampoco.
                gestorB.hacerConCsrf(json(put(ESPACIOS + "/" + salaB + "/franjas/" + franjaA), cambioFranja)),
                gestorB.hacerConCsrf(delete(ESPACIOS + "/" + salaB + "/franjas/" + franjaA)),
                gestorB.hacerConCsrf(delete(ESPACIOS + "/" + salaA)))) {
            assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(404);
        }
        // Lo ajeno da la misma respuesta que lo que no existe.
        String ajeno = cuerpo(gestorB.hacer(get(ESPACIOS + "/" + salaA))).replaceAll("\"instance\":\"[^\"]*\"", "");
        String inexistente = cuerpo(gestorB.hacer(get(ESPACIOS + "/" + UUID.randomUUID())))
                .replaceAll("\"instance\":\"[^\"]*\"", "");
        assertThat(ajeno).isEqualTo(inexistente);
        assertThat((List<String>) JsonPath.read(cuerpo(gestorB.hacer(get(ESPACIOS).param("archivados", "true"))),
                "$[*].id")).containsExactly(salaB);

        String detalleA = cuerpo(gestorA.hacer(get(ESPACIOS + "/" + salaA)));
        assertThat((String) JsonPath.read(detalleA, "$.nombre")).isEqualTo("Solo de A");
        assertThat((String) JsonPath.read(detalleA, "$.franjas[0].nombre")).isEqualTo("Día completo");
        assertThat((Boolean) JsonPath.read(detalleA, "$.archivado")).isFalse();
    }

    // --- Autorización ----------------------------------------------------------------------------

    @Test
    void conVerSeConsultaPeroNoSeEscribeYSinPermisoNiSeConsulta() throws Exception {
        String sala = crear(gestorA, espacio("Sala", null, null, null, null));
        String franja = JsonPath.read(cuerpo(gestorA.hacer(get(ESPACIOS + "/" + sala))), "$.franjas[0].id");
        Navegador lector = personaCon(entidadA, "RESERVAS:VER");
        assertThat(estado(lector.hacer(get(ESPACIOS)))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(ESPACIOS + "/" + sala)))).isEqualTo(200);

        Navegador nadie = personaCon(entidadA, "CENSO:EDITAR");
        assertThat(estado(nadie.hacer(get(ESPACIOS)))).isEqualTo(403);
        assertThat(estado(nadie.hacer(get(ESPACIOS + "/" + sala)))).isEqualTo(403);

        String cuerpoFranja = conVersion(franja("F", "DIA_COMPLETO", null, null, null, null, "[1]", null), 0);
        for (Navegador sinEditar : List.of(lector, nadie)) {
            for (MvcResult resultado : List.of(
                    sinEditar.hacerConCsrf(json(post(ESPACIOS), espacio("Otra", null, null, null, null))),
                    sinEditar.hacerConCsrf(json(put(ESPACIOS + "/" + sala), conVersion(espacio("X", null, null, null, null), 0))),
                    sinEditar.hacerConCsrf(post(ESPACIOS + "/" + sala + "/archivar")),
                    sinEditar.hacerConCsrf(delete(ESPACIOS + "/" + sala)),
                    sinEditar.hacerConCsrf(json(post(ESPACIOS + "/" + sala + "/franjas"), cuerpoFranja)),
                    sinEditar.hacerConCsrf(json(put(ESPACIOS + "/" + sala + "/franjas/" + franja), cuerpoFranja)),
                    sinEditar.hacerConCsrf(delete(ESPACIOS + "/" + sala + "/franjas/" + franja)))) {
                assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(403);
            }
        }
        assertThat((String) JsonPath.read(cuerpo(gestorA.hacer(get(ESPACIOS + "/" + sala))), "$.nombre")).isEqualTo("Sala");
    }

    // --- Apoyo -----------------------------------------------------------------------------------

    private void activarReservas(UUID entidad) {
        jdbc.update("INSERT INTO entidad_modulo (id, entidad_id, modulo, activo) VALUES (?, ?, 'RESERVAS', true)",
                UUID.randomUUID(), entidad);
    }

    private static String espacio(String nombre, String normas, Integer aforo, Integer min, Integer max) {
        return """
                {"nombre": "%s", "normas": %s, "aforo": %s, "antelacionMinDias": %s, "antelacionMaxDias": %s}"""
                .formatted(nombre, normas == null ? "null" : "\"" + normas + "\"", aforo, min, max);
    }

    private static String franja(String nombre, String tipo, String inicio, String fin, Integer durMin, Integer durMax,
            String dias, String coste) {
        return """
                {"nombre": "%s", "tipo": "%s", "horaInicio": %s, "horaFin": %s, "duracionMinHoras": %s,
                 "duracionMaxHoras": %s, "dias": %s, "coste": %s}"""
                .formatted(nombre, tipo, texto(inicio), texto(fin), durMin, durMax, dias, coste);
    }

    private static String conVersion(String cuerpo, long version) {
        return cuerpo.replaceFirst("\\{", "{\"version\": " + version + ", ");
    }

    private static String texto(String valor) {
        return valor == null ? "null" : "\"" + valor + "\"";
    }

    private static String crear(Navegador navegador, String cuerpo) throws Exception {
        MvcResult resultado = navegador.hacerConCsrf(json(post(ESPACIOS), cuerpo));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(201);
        return JsonPath.read(cuerpo(resultado), "$.id");
    }

    private static String crearFranja(Navegador navegador, String espacio, String cuerpo) throws Exception {
        MvcResult resultado = navegador.hacerConCsrf(json(post(ESPACIOS + "/" + espacio + "/franjas"), cuerpo));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(201);
        return JsonPath.read(cuerpo(resultado), "$.id");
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

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder peticion, String cuerpo) {
        return peticion.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
    }

    private static int estado(MvcResult resultado) {
        return resultado.getResponse().getStatus();
    }

    private static String cuerpo(MvcResult resultado) throws Exception {
        return resultado.getResponse().getContentAsString();
    }

    private static String error(MvcResult resultado) throws Exception {
        return JsonPath.read(cuerpo(resultado), "$.error");
    }

    private static String campo(MvcResult resultado) throws Exception {
        List<String> campos = JsonPath.read(cuerpo(resultado), "$..campo");
        return campos.isEmpty() ? null : campos.get(0);
    }
}
