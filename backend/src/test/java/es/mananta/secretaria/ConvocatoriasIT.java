package es.mananta.secretaria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Convocatorias: envío sin duplicados, calendario, portal, asistencia y quórum, y acceso cruzado (S24). */
class ConvocatoriasIT extends PruebaAccesoCruzado {

    private static final String CONVOCATORIAS = "/api/secretaria/convocatorias";
    private static final String PORTAL = "/api/portal/convocatorias";
    private static final String HERMANOS = "/api/censo/hermanos";
    private static final String EVENTOS = "/api/calendario/eventos";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private Navegador secretariaA;
    private Navegador secretariaB;
    private Navegador censoA;
    private Navegador censoB;
    private String juntaA;
    private String juntaB;
    private String dentroDeUnMes;

    @BeforeEach
    void preparar() throws Exception {
        AUTH.olvidarFallos();
        secretariaA = personaCon(entidadA, "SECRETARIA:EDITAR", "CALENDARIO:EDITAR", "CONFIGURACION:EDITAR");
        secretariaB = personaCon(entidadB, "SECRETARIA:EDITAR");
        censoA = personaCon(entidadA, "CENSO:EDITAR");
        censoB = personaCon(entidadB, "CENSO:EDITAR");
        juntaA = actoNuevo(entidadA, "Junta ordinaria");
        juntaB = actoNuevo(entidadB, "Junta ordinaria");
        dentroDeUnMes = LocalDate.now(MADRID).plusDays(30).toString();
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void reenviarNoDuplicaElCorreoAQuienYaLaRecibio() throws Exception {
        hermano(censoA, "Uno", "uno@ejemplo.org");
        String sinCorreo = hermano(censoA, "SinCorreo", null);
        hermano(censoA, "Tres", "tres@ejemplo.org");
        // Misma dirección que «Uno» (p. ej. un dependiente con el correo de su pagador): un solo correo.
        hermano(censoA, "Cuatro", "UNO@ejemplo.org");
        String id = crear(secretariaA, convocatoria(juntaA, dentroDeUnMes, "TODOS", List.of(), List.of()));

        String alcance = cuerpo(secretariaA.hacer(get(CONVOCATORIAS + "/" + id + "/alcance")));
        assertThat((Integer) JsonPath.read(alcance, "$.convocados")).isEqualTo(4);
        assertThat((Integer) JsonPath.read(alcance, "$.correos")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(alcance, "$.sinCorreo")).isEqualTo(1);

        assertThat(enviar(secretariaA, id, "convocar")).isEqualTo(2);
        assertThat(correos("Convocatoria:%")).containsExactlyInAnyOrder("uno@ejemplo.org", "tres@ejemplo.org");
        assertThat(enviar(secretariaA, id, "reenviar")).isZero();
        assertThat(enviar(secretariaA, id, "reenviar")).isZero();
        assertThat((Integer) JsonPath.read(cuerpo(secretariaA.hacer(get(CONVOCATORIAS + "/" + id + "/alcance"))),
                "$.pendientes")).isZero();

        // Quien no tenía correo y ya lo tiene: el reenvío le llega solo a él.
        jdbc.update("UPDATE hermano SET email = 'dos@ejemplo.org' WHERE id = ?", UUID.fromString(sinCorreo));
        assertThat((Integer) JsonPath.read(cuerpo(secretariaA.hacer(get(CONVOCATORIAS + "/" + id + "/alcance"))),
                "$.pendientes")).isEqualTo(1);
        assertThat(enviar(secretariaA, id, "reenviar")).isEqualTo(1);

        // Un alta posterior se añade a la convocatoria y recibe el correo con «Reenviar».
        String nuevo = hermano(censoA, "Nuevo", "nuevo@ejemplo.org");
        MvcResult anadir = secretariaA.hacerConCsrf(json(post(CONVOCATORIAS + "/" + id + "/convocados"),
                "{\"hermanos\": [\"" + nuevo + "\"]}"));
        assertThat(estado(anadir)).as(cuerpo(anadir)).isEqualTo(200);
        // Añadirlo dos veces no lo repite.
        secretariaA.hacerConCsrf(json(post(CONVOCATORIAS + "/" + id + "/convocados"), "{\"hermanos\": [\"" + nuevo + "\"]}"));
        assertThat(enviar(secretariaA, id, "reenviar")).isEqualTo(1);
        assertThat(enviar(secretariaA, id, "reenviar")).isZero();

        assertThat(correos("Convocatoria:%")).hasSize(4).doesNotHaveDuplicates();
        String convocados = cuerpo(secretariaA.hacer(get(CONVOCATORIAS + "/" + id + "/convocados")));
        assertThat((List<Object>) JsonPath.read(convocados, "$[*].id")).hasSize(5);
        assertThat((List<Object>) JsonPath.read(convocados, "$[?(@.recibidaEn == null)]")).isEmpty();
        // Nunca se guarda ni se devuelve la dirección.
        assertThat(convocados).doesNotContain("@ejemplo.org");
        assertThat(jdbc.queryForList("SELECT email_huella FROM convocatoria_envio", String.class))
                .allMatch(h -> h.matches("[0-9a-f]{64}"));
        // El correo lleva el orden del día y los datos de la reunión.
        String texto = jdbc.queryForObject("SELECT cuerpo_texto FROM correo_saliente WHERE destinatario = 'tres@ejemplo.org'",
                String.class);
        assertThat(texto).contains("1. Lectura del acta anterior", "2. Ruegos y preguntas", "20:30", "En el cuartel");
    }

    @Test
    void dosReenviosALaVezNoDuplican() throws Exception {
        hermano(censoA, "Primero", "primero@ejemplo.org");
        String id = crear(secretariaA, convocatoria(juntaA, dentroDeUnMes, "TODOS", List.of(), List.of()));
        enviar(secretariaA, id, "convocar");
        String a = hermano(censoA, "Alta A", "alta.a@ejemplo.org");
        String b = hermano(censoA, "Alta B", "alta.b@ejemplo.org");
        secretariaA.hacerConCsrf(json(post(CONVOCATORIAS + "/" + id + "/convocados"),
                "{\"hermanos\": [\"" + a + "\", \"" + b + "\"]}"));

        ExecutorService hilos = Executors.newFixedThreadPool(2);
        List<Integer> enviados = Collections.synchronizedList(new ArrayList<>());
        try {
            List<Callable<Integer>> tareas = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                tareas.add(() -> {
                    MvcResult r = secretariaA.hacerConCsrf(post(CONVOCATORIAS + "/" + id + "/reenviar"));
                    assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
                    enviados.add(JsonPath.read(cuerpo(r), "$.correos"));
                    return 0;
                });
            }
            for (Future<Integer> f : hilos.invokeAll(tareas)) {
                f.get();
            }
        } finally {
            hilos.shutdown();
        }
        assertThat(enviados).containsExactlyInAnyOrder(2, 0);
        assertThat(correos("Convocatoria:%")).hasSize(3).doesNotHaveDuplicates();
    }

    // --- Calendario ------------------------------------------------------------------------------

    @Test
    void laConvocatoriaApareceEnElCalendarioYSoloSeCambiaDesdeSecretaria() throws Exception {
        hermano(censoA, "Uno", "uno@ejemplo.org");
        String id = crear(secretariaA, convocatoria(juntaA, dentroDeUnMes, "TODOS", List.of(), List.of()));
        // Un acto usado por una convocatoria (aunque sea un borrador) no se puede borrar.
        MvcResult borrarActo = secretariaA.hacerConCsrf(delete("/api/entidad/actos/" + juntaA));
        assertThat(estado(borrarActo)).as(cuerpo(borrarActo)).isEqualTo(409);
        assertThat(error(borrarActo)).isEqualTo("en_uso");

        enviar(secretariaA, id, "convocar");
        String detalle = cuerpo(secretariaA.hacer(get(CONVOCATORIAS + "/" + id)));
        String evento = JsonPath.read(detalle, "$.eventoId");
        String vista = cuerpo(secretariaA.hacer(get(EVENTOS + "/" + evento)));
        assertThat((String) JsonPath.read(vista, "$.origen")).isEqualTo("CONVOCATORIA");
        assertThat((String) JsonPath.read(vista, "$.origenId")).isEqualTo(id);
        assertThat((String) JsonPath.read(vista, "$.visibilidad")).isEqualTo("TODOS");
        assertThat((String) JsonPath.read(vista, "$.horaInicio")).startsWith("20:00");
        assertThat((String) JsonPath.read(vista, "$.descripcion")).contains("1. Lectura del acta anterior");

        // Desde el calendario no se cambia ni se borra.
        MvcResult cambiar = secretariaA.hacerConCsrf(json(put(EVENTOS + "/" + evento), """
                {"titulo": "Otro", "fechaInicio": "%s", "horaInicio": "10:00", "todoElDia": false}""".formatted(dentroDeUnMes)));
        assertThat(estado(cambiar)).isEqualTo(409);
        assertThat(error(cambiar)).isEqualTo("gestionado_por_convocatoria");
        assertThat(error(secretariaA.hacerConCsrf(delete(EVENTOS + "/" + evento)))).isEqualTo("gestionado_por_convocatoria");
        assertThat(error(secretariaA.hacerConCsrf(post(EVENTOS + "/" + evento + "/cancelar"))))
                .isEqualTo("gestionado_por_convocatoria");

        // Cambiar la hora en la convocatoria cambia el evento; cancelarla lo cancela.
        String cambio = convocatoria(juntaA, dentroDeUnMes, "TODOS", List.of(), List.of()).replace("\"20:00\"", "\"21:00\"").replace("\"20:30\"", "\"21:30\"");
        MvcResult editar = secretariaA.hacerConCsrf(json(put(CONVOCATORIAS + "/" + id), cambio));
        assertThat(estado(editar)).as(cuerpo(editar)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(secretariaA.hacer(get(EVENTOS + "/" + evento))), "$.horaInicio"))
                .startsWith("21:00");
        assertThat(enviar(secretariaA, id, "avisar-cambio")).isEqualTo(1);
        assertThat(enviar(secretariaA, id, "avisar-cambio")).isEqualTo(1);
        assertThat(correos("Cambio en la convocatoria%")).hasSize(2);

        MvcResult cancelar = secretariaA.hacerConCsrf(json(post(CONVOCATORIAS + "/" + id + "/cancelar"), "{\"avisar\": true}"));
        assertThat(estado(cancelar)).as(cuerpo(cancelar)).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(cancelar), "$.correos")).isEqualTo(1);
        assertThat((Boolean) JsonPath.read(cuerpo(secretariaA.hacer(get(EVENTOS + "/" + evento))), "$.cancelado")).isTrue();
        assertThat(estado(secretariaA.hacerConCsrf(json(post(CONVOCATORIAS + "/" + id + "/cancelar"), "{}"))))
                .isEqualTo(409);
    }

    @Test
    void unaSeleccionCreaUnEventoSoloCargos() throws Exception {
        UUID junta = perfilNuevo(entidadA, "Junta de gobierno");
        String vocal = hermano(censoA, "Vocal", "vocal@ejemplo.org");
        Persona persona = Persona.nueva("Vocal", "hermano");
        UUID usuario = hermanoConPersona(persona, entidadA, vocal);
        darPerfil(usuario, entidadA, junta);
        // Con el cargo pero sin ficha: se le convoca por su acceso y le llega al correo de su cuenta.
        Persona sinFicha = Persona.nueva("Sin ficha", "hermano");
        UUID usuarioSinFicha = datos.usuarioEn(sinFicha, entidadA);
        darPerfil(usuarioSinFicha, entidadA, junta);
        String suelto = hermano(censoA, "Suelto", "suelto@ejemplo.org");
        hermano(censoA, "No convocado", "no@ejemplo.org");

        String id = crear(secretariaA, convocatoria(juntaA, dentroDeUnMes, "SELECCION", List.of(junta.toString()),
                List.of(suelto, vocal)));
        assertThat(enviar(secretariaA, id, "convocar")).isEqualTo(3);
        assertThat(correos("Convocatoria:%")).containsExactlyInAnyOrder("vocal@ejemplo.org", "suelto@ejemplo.org",
                sinFicha.email().toLowerCase());
        String evento = JsonPath.read(cuerpo(secretariaA.hacer(get(CONVOCATORIAS + "/" + id))), "$.eventoId");
        assertThat((String) JsonPath.read(cuerpo(secretariaA.hacer(get(EVENTOS + "/" + evento))), "$.visibilidad"))
                .isEqualTo("SOLO_CARGOS");

        // En el portal la ve quien está convocado por su ficha y quien lo está por su acceso.
        assertThat(proximas(entrar(persona, entidadA))).containsExactly(id);
        assertThat(proximas(entrar(sinFicha, entidadA))).containsExactly(id);
    }

    // --- Portal ----------------------------------------------------------------------------------

    @Test
    void elConvocadoLaVeYConfirmaYLosDemasNo() throws Exception {
        String convocado = hermano(censoA, "Convocado", "c@ejemplo.org");
        String otro = hermano(censoA, "Otro", null);
        Navegador hermano = hermanoCon(entidadA, convocado);
        Navegador noConvocado = hermanoCon(entidadA, otro);

        String borrador = crear(secretariaA, convocatoria(juntaA, dentroDeUnMes, "SELECCION", List.of(), List.of(convocado)));
        assertThat(proximas(hermano)).isEmpty();
        assertThat(estado(hermano.hacer(get(PORTAL + "/" + borrador)))).isEqualTo(404);

        enviar(secretariaA, borrador, "convocar");
        assertThat(proximas(hermano)).containsExactly(borrador);
        String detalle = cuerpo(hermano.hacer(get(PORTAL + "/" + borrador)));
        assertThat((List<String>) JsonPath.read(detalle, "$.puntos")).containsExactly("Lectura del acta anterior",
                "Ruegos y preguntas");
        assertThat((Boolean) JsonPath.read(detalle, "$.puedeConfirmar")).isTrue();

        // Quien no está convocado no la ve: el mismo 404 que algo que no existe.
        assertThat(proximas(noConvocado)).isEmpty();
        String esperado = null;
        for (String id : List.of(borrador, UUID.randomUUID().toString())) {
            MvcResult r = noConvocado.hacer(get(PORTAL + "/" + id));
            assertThat(estado(r)).isEqualTo(404);
            String cuerpo = cuerpo(r).replaceAll("\"instance\":\"[^\"]*\"", "");
            esperado = esperado == null ? cuerpo : esperado;
            assertThat(cuerpo).isEqualTo(esperado);
        }
        assertThat(estado(noConvocado.hacerConCsrf(json(put(PORTAL + "/" + borrador + "/confirmacion"),
                "{\"confirmacion\": \"SI\"}")))).isEqualTo(404);

        MvcResult confirmar = hermano.hacerConCsrf(json(put(PORTAL + "/" + borrador + "/confirmacion"),
                "{\"confirmacion\": \"SI\"}"));
        assertThat(estado(confirmar)).as(cuerpo(confirmar)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(confirmar), "$.miConfirmacion")).isEqualTo("SI");
        assertThat((List<String>) JsonPath.read(cuerpo(secretariaA.hacer(get(CONVOCATORIAS + "/" + borrador + "/convocados"))),
                "$[*].confirmacion")).containsExactly("SI");

        // Pasada la hora ya no se confirma, y pasa a «pasadas».
        jdbc.update("UPDATE convocatoria SET primera = now() - interval '2 days' WHERE id = ?", UUID.fromString(borrador));
        MvcResult tarde = hermano.hacerConCsrf(json(put(PORTAL + "/" + borrador + "/confirmacion"), "{\"confirmacion\": \"NO\"}"));
        assertThat(estado(tarde)).isEqualTo(409);
        String mias = cuerpo(hermano.hacer(get(PORTAL)));
        assertThat((List<String>) JsonPath.read(mias, "$.pasadas[*].id")).containsExactly(borrador);
    }

    // --- Acceso cruzado --------------------------------------------------------------------------

    @Test
    void lasConvocatoriasDeUnaEntidadNoSeVenNiSeTocanDesdeOtra() throws Exception {
        String deA = hermano(censoA, "De A", "a@ejemplo.org");
        String id = crear(secretariaA, convocatoria(juntaA, dentroDeUnMes, "TODOS", List.of(), List.of()));
        String cuerpoB = convocatoria(juntaB, dentroDeUnMes, "TODOS", List.of(), List.of());

        for (MvcResult r : List.of(
                secretariaB.hacer(get(CONVOCATORIAS + "/" + id)),
                secretariaB.hacer(get(CONVOCATORIAS + "/" + id + "/convocados")),
                secretariaB.hacer(get(CONVOCATORIAS + "/" + id + "/alcance")),
                secretariaB.hacerConCsrf(json(put(CONVOCATORIAS + "/" + id), cuerpoB)),
                secretariaB.hacerConCsrf(post(CONVOCATORIAS + "/" + id + "/convocar")),
                secretariaB.hacerConCsrf(post(CONVOCATORIAS + "/" + id + "/reenviar")),
                secretariaB.hacerConCsrf(post(CONVOCATORIAS + "/" + id + "/avisar-cambio")),
                secretariaB.hacerConCsrf(json(post(CONVOCATORIAS + "/" + id + "/cancelar"), "{}")),
                secretariaB.hacerConCsrf(json(put(CONVOCATORIAS + "/" + id + "/quorum"), "{\"quorumSegunda\": 0}")),
                secretariaB.hacerConCsrf(post(CONVOCATORIAS + "/" + id + "/cerrar-asistencia")),
                secretariaB.hacerConCsrf(delete(CONVOCATORIAS + "/" + id)))) {
            assertThat(estado(r)).as(cuerpo(r)).isEqualTo(404);
        }
        assertThat(cuerpo(secretariaB.hacer(get(CONVOCATORIAS)))).doesNotContain(id);
        assertThat((String) JsonPath.read(cuerpo(secretariaA.hacer(get(CONVOCATORIAS + "/" + id))), "$.estado"))
                .isEqualTo("BORRADOR");

        // B no usa el acto ni los hermanos de A.
        MvcResult conActo = secretariaB.hacerConCsrf(json(post(CONVOCATORIAS),
                convocatoria(juntaA, dentroDeUnMes, "TODOS", List.of(), List.of())));
        assertThat(estado(conActo)).isEqualTo(422);
        assertThat(campo(conActo)).isEqualTo("tipoActoId");
        MvcResult conHermano = secretariaB.hacerConCsrf(json(post(CONVOCATORIAS),
                convocatoria(juntaB, dentroDeUnMes, "SELECCION", List.of(), List.of(deA))));
        assertThat(estado(conHermano)).isEqualTo(422);
        assertThat(campo(conHermano)).isEqualTo("hermanos");

        // Convocada en A: el portal de B no la ve, ni la asistencia de B toca sus convocados.
        enviar(secretariaA, id, "convocar");
        Navegador enB = hermanoCon(entidadB, hermano(censoB, "De B", null));
        assertThat(proximas(enB)).isEmpty();
        assertThat(estado(enB.hacer(get(PORTAL + "/" + id)))).isEqualTo(404);
        String convocadoA = ((List<String>) JsonPath.read(cuerpo(secretariaA.hacer(get(CONVOCATORIAS + "/" + id + "/convocados"))),
                "$[*].id")).get(0);
        String deB = crear(secretariaB, cuerpoB);
        enviar(secretariaB, deB, "convocar");
        jdbc.update("UPDATE convocatoria SET primera = now() - interval '1 minute' WHERE id = ?", UUID.fromString(deB));
        MvcResult cruzada = secretariaB.hacerConCsrf(json(put(CONVOCATORIAS + "/" + deB + "/asistencia"), """
                {"cambios": [{"convocadoId": "%s", "asistencia": "PRESENTE"}]}""".formatted(convocadoA)));
        assertThat(estado(cruzada)).isEqualTo(422);
        // B no puede añadir a su convocatoria un hermano de A.
        assertThat(estado(secretariaB.hacerConCsrf(json(post(CONVOCATORIAS + "/" + deB + "/convocados"),
                "{\"hermanos\": [\"" + deA + "\"]}")))).isEqualTo(422);
    }

    // --- Asistencia y quórum ---------------------------------------------------------------------

    @Test
    void laAsistenciaSeRegistraElDiaDeLaReunionYCalculaElQuorum() throws Exception {
        for (int i = 1; i <= 5; i++) {
            hermano(censoA, "H" + i, null);
        }
        String id = crear(secretariaA, convocatoria(juntaA, dentroDeUnMes, "TODOS", List.of(), List.of()));
        enviar(secretariaA, id, "convocar");
        List<String> convocados = JsonPath.read(cuerpo(secretariaA.hacer(get(CONVOCATORIAS + "/" + id + "/convocados"))),
                "$[*].id");
        assertThat(convocados).hasSize(5);

        // Antes del día de la reunión no se registra.
        assertThat(estado(marcar(id, convocados.get(0), "PRESENTE"))).isEqualTo(409);
        assertThat(estado(secretariaA.hacerConCsrf(post(CONVOCATORIAS + "/" + id + "/cerrar-asistencia")))).isEqualTo(409);

        jdbc.update("UPDATE convocatoria SET primera = now() - interval '1 minute', segunda = now() + interval '1 minute' "
                + "WHERE id = ?", UUID.fromString(id));
        String detalle = cuerpo(marcar(id, convocados.get(0), "PRESENTE"));
        // 5 convocados: mitad más uno = 3 en primera; en segunda, sin mínimo (al menos uno).
        assertThat((Integer) JsonPath.read(detalle, "$.quorum.requeridosPrimera")).isEqualTo(3);
        assertThat((Integer) JsonPath.read(detalle, "$.quorum.requeridosSegunda")).isEqualTo(1);
        assertThat((String) JsonPath.read(detalle, "$.quorum.resultado")).isEqualTo("SEGUNDA");
        marcar(id, convocados.get(1), "PRESENTE");
        detalle = cuerpo(marcar(id, convocados.get(2), "PRESENTE"));
        assertThat((String) JsonPath.read(detalle, "$.quorum.resultado")).isEqualTo("PRIMERA");
        detalle = cuerpo(marcar(id, convocados.get(3), "EXCUSADO"));
        assertThat((Integer) JsonPath.read(detalle, "$.quorum.presentes")).isEqualTo(3);
        assertThat((Integer) JsonPath.read(detalle, "$.quorum.excusados")).isEqualTo(1);

        // Quórum propio: 80 % en primera (4 de 5) y 50 % en segunda (3 de 5).
        detalle = cuerpo(secretariaA.hacerConCsrf(json(put(CONVOCATORIAS + "/" + id + "/quorum"),
                "{\"quorumPrimera\": 80, \"quorumSegunda\": 50}")));
        assertThat((Integer) JsonPath.read(detalle, "$.quorum.requeridosPrimera")).isEqualTo(4);
        assertThat((String) JsonPath.read(detalle, "$.quorum.resultado")).isEqualTo("SEGUNDA");
        assertThat(estado(secretariaA.hacerConCsrf(json(put(CONVOCATORIAS + "/" + id + "/quorum"),
                "{\"quorumPrimera\": 101, \"quorumSegunda\": 0}")))).isEqualTo(422);

        // Cerrar: celebrada y la lista queda fija; reabrir la devuelve a convocada.
        MvcResult cerrar = secretariaA.hacerConCsrf(post(CONVOCATORIAS + "/" + id + "/cerrar-asistencia"));
        assertThat((String) JsonPath.read(cuerpo(cerrar), "$.estado")).isEqualTo("CELEBRADA");
        assertThat(estado(marcar(id, convocados.get(4), "PRESENTE"))).isEqualTo(409);
        assertThat(estado(secretariaA.hacerConCsrf(post(CONVOCATORIAS + "/" + id + "/reenviar")))).isEqualTo(409);
        MvcResult reabrir = secretariaA.hacerConCsrf(post(CONVOCATORIAS + "/" + id + "/reabrir-asistencia"));
        assertThat((String) JsonPath.read(cuerpo(reabrir), "$.estado")).isEqualTo("CONVOCADA");
        assertThat(estado(marcar(id, convocados.get(4), "PRESENTE"))).isEqualTo(200);
        assertThat(estado(secretariaA.hacerConCsrf(post(CONVOCATORIAS + "/" + id + "/reabrir-asistencia")))).isEqualTo(409);

        // La lista refleja la asistencia y la lista de Gestión cuenta presentes.
        String lista = cuerpo(secretariaA.hacer(get(CONVOCATORIAS)));
        assertThat((List<Integer>) JsonPath.read(lista, "$.elementos[?(@.id == '" + id + "')].presentes")).containsExactly(4);
    }

    // --- Estados y validaciones ------------------------------------------------------------------

    @Test
    void losEstadosYLosDatosSeValidan() throws Exception {
        hermano(censoA, "Uno", "uno@ejemplo.org");
        String base = convocatoria(juntaA, dentroDeUnMes, "TODOS", List.of(), List.of());
        record Caso(String cuerpo, String campo) {
        }
        String treintaYUno = IntStream.rangeClosed(1, 31).mapToObj(i -> "\"Punto " + i + "\"").reduce((a, b) -> a + ", " + b)
                .orElseThrow();
        for (Caso caso : List.of(
                new Caso(base.replace("\"horaSegunda\": \"20:30\"", "\"horaSegunda\": \"19:00\""), "horaSegunda"),
                new Caso(base.replace("[\"Lectura del acta anterior\", \"Ruegos y preguntas\"]", "[\" \"]"), "puntos"),
                new Caso(base.replace("[\"Lectura del acta anterior\", \"Ruegos y preguntas\"]", "[" + treintaYUno + "]"), "puntos"),
                new Caso(base.replace("\"TODOS\"", "\"SELECCION\""), "destino"),
                new Caso(base.replace(juntaA, UUID.randomUUID().toString()), "tipoActoId"))) {
            MvcResult r = secretariaA.hacerConCsrf(json(post(CONVOCATORIAS), caso.cuerpo()));
            assertThat(estado(r)).as(caso.campo() + ": " + cuerpo(r)).isEqualTo(422);
            assertThat(campo(r)).isEqualTo(caso.campo());
        }

        // Sin título, el del tipo de acto.
        String id = crear(secretariaA, base.replace("\"titulo\": \"Junta de marzo\", ", ""));
        assertThat((String) JsonPath.read(cuerpo(secretariaA.hacer(get(CONVOCATORIAS + "/" + id))), "$.titulo"))
                .isEqualTo("Junta ordinaria");

        // En el pasado no se convoca.
        String pasada = crear(secretariaA, convocatoria(juntaA, LocalDate.now(MADRID).minusDays(1).toString(), "TODOS",
                List.of(), List.of()));
        MvcResult convocarPasada = secretariaA.hacerConCsrf(post(CONVOCATORIAS + "/" + pasada + "/convocar"));
        assertThat(estado(convocarPasada)).isEqualTo(422);
        assertThat(campo(convocarPasada)).isEqualTo("fecha");

        // Convocada: el orden del día y los destinatarios quedan fijos; el lugar se puede cambiar.
        enviar(secretariaA, id, "convocar");
        assertThat(estado(secretariaA.hacerConCsrf(post(CONVOCATORIAS + "/" + id + "/convocar")))).isEqualTo(409);
        MvcResult otroOrden = secretariaA.hacerConCsrf(json(put(CONVOCATORIAS + "/" + id),
                base.replace("\"titulo\": \"Junta de marzo\", ", "").replace("Ruegos y preguntas", "Otro punto")));
        assertThat(estado(otroOrden)).isEqualTo(409);
        assertThat(error(otroOrden)).isEqualTo("estado_no_valido");
        MvcResult otroLugar = secretariaA.hacerConCsrf(json(put(CONVOCATORIAS + "/" + id),
                base.replace("\"titulo\": \"Junta de marzo\", ", "").replace("En el cuartel", "En la parroquia")));
        assertThat(estado(otroLugar)).as(cuerpo(otroLugar)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(otroLugar), "$.lugar")).isEqualTo("En la parroquia");
        assertThat(estado(secretariaA.hacerConCsrf(delete(CONVOCATORIAS + "/" + id)))).isEqualTo(409);

        // Un borrador se borra.
        assertThat(estado(secretariaA.hacerConCsrf(delete(CONVOCATORIAS + "/" + pasada)))).isEqualTo(204);
        assertThat(estado(secretariaA.hacer(get(CONVOCATORIAS + "/" + pasada)))).isEqualTo(404);

        // Sin nadie a quien convocar.
        String vacia = crear(secretariaB, convocatoria(juntaB, dentroDeUnMes, "TODOS", List.of(), List.of()));
        MvcResult sinNadie = secretariaB.hacerConCsrf(post(CONVOCATORIAS + "/" + vacia + "/convocar"));
        assertThat(estado(sinNadie)).isEqualTo(422);
        assertThat(campo(sinNadie)).isEqualTo("destino");
    }

    @Test
    void conVerSeConsultaPeroNoSeEscribeYSinPermisoNiSeConsulta() throws Exception {
        String id = crear(secretariaA, convocatoria(juntaA, dentroDeUnMes, "TODOS", List.of(), List.of()));
        Navegador lector = personaCon(entidadA, "SECRETARIA:VER");
        Navegador ajeno = personaCon(entidadA, "CENSO:VER");
        assertThat(estado(lector.hacer(get(CONVOCATORIAS)))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(CONVOCATORIAS + "/" + id)))).isEqualTo(200);
        assertThat(estado(lector.hacerConCsrf(post(CONVOCATORIAS + "/" + id + "/convocar")))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(post(CONVOCATORIAS),
                convocatoria(juntaA, dentroDeUnMes, "TODOS", List.of(), List.of()))))).isEqualTo(403);
        assertThat(estado(ajeno.hacer(get(CONVOCATORIAS)))).isEqualTo(403);
    }

    @Test
    void conLaEntidadEnSoloLecturaNoSeConvoca() throws Exception {
        hermano(censoA, "Uno", "uno@ejemplo.org");
        String id = crear(secretariaA, convocatoria(juntaA, dentroDeUnMes, "TODOS", List.of(), List.of()));
        datos.estadoEntidad(entidadA, "SOLO_LECTURA");
        try {
            MvcResult r = secretariaA.hacerConCsrf(post(CONVOCATORIAS + "/" + id + "/convocar"));
            assertThat(estado(r)).isEqualTo(409);
            assertThat(error(r)).isEqualTo("entidad_solo_lectura");
        } finally {
            datos.estadoEntidad(entidadA, "ACTIVA");
        }
        assertThat(correos("Convocatoria:%")).isEmpty();
    }

    // --- Utilidades ------------------------------------------------------------------------------

    private static String convocatoria(String tipoActo, String fecha, String destino, List<String> perfiles,
            List<String> hermanos) {
        return """
                {"tipoActoId": "%s", "titulo": "Junta de marzo", "fecha": "%s", "horaPrimera": "20:00",
                 "horaSegunda": "20:30", "lugar": "En el cuartel", "observaciones": "Se ruega puntualidad.",
                 "puntos": ["Lectura del acta anterior", "Ruegos y preguntas"], "destino": "%s",
                 "perfiles": [%s], "hermanos": [%s]}""".formatted(tipoActo, fecha, destino, comillas(perfiles),
                comillas(hermanos));
    }

    private static String comillas(List<String> ids) {
        return String.join(", ", ids.stream().map(id -> "\"" + id + "\"").toList());
    }

    private String crear(Navegador navegador, String cuerpo) throws Exception {
        MvcResult resultado = navegador.hacerConCsrf(json(post(CONVOCATORIAS), cuerpo));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(201);
        return JsonPath.read(cuerpo(resultado), "$.id");
    }

    /** Lanza un envío (convocar, reenviar, avisar-cambio) y devuelve los correos en cola. */
    private static int enviar(Navegador navegador, String id, String accion) throws Exception {
        MvcResult resultado = navegador.hacerConCsrf(post(CONVOCATORIAS + "/" + id + "/" + accion));
        assertThat(estado(resultado)).as(accion + ": " + cuerpo(resultado)).isEqualTo(200);
        return JsonPath.read(cuerpo(resultado), "$.correos");
    }

    private MvcResult marcar(String id, String convocado, String asistencia) throws Exception {
        return secretariaA.hacerConCsrf(json(put(CONVOCATORIAS + "/" + id + "/asistencia"), """
                {"cambios": [{"convocadoId": "%s", "asistencia": "%s"}]}""".formatted(convocado, asistencia)));
    }

    private List<String> correos(String asunto) {
        return jdbc.queryForList("SELECT destinatario FROM correo_saliente WHERE entidad_id = ? AND asunto LIKE ?",
                String.class, entidadA, asunto);
    }

    private static List<String> proximas(Navegador navegador) throws Exception {
        MvcResult resultado = navegador.hacer(get(PORTAL));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(200);
        return JsonPath.read(cuerpo(resultado), "$.proximas[*].id");
    }

    private String hermano(Navegador navegador, String nombre, String email) throws Exception {
        String extra = email == null ? "" : ", \"email\": \"" + email + "\"";
        MvcResult resultado = navegador.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba"%s}""".formatted(nombre, extra)));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(201);
        return JsonPath.read(cuerpo(resultado), "$.id");
    }

    private String actoNuevo(UUID entidad, String nombre) {
        UUID acto = UUID.randomUUID();
        jdbc.update("INSERT INTO tipo_acto (id, entidad_id, nombre, orden) VALUES (?, ?, ?, 0)", acto, entidad, nombre);
        return acto.toString();
    }

    private UUID perfilNuevo(UUID entidad, String nombre) {
        UUID perfil = UUID.randomUUID();
        String codigo = "C_" + perfil.toString().substring(0, 8).toUpperCase();
        jdbc.update("INSERT INTO perfil (id, entidad_id, codigo, nombre, tipo, editable) VALUES (?, ?, ?, ?, 'CARGO', true)",
                perfil, entidad, codigo, nombre + " " + codigo);
        return perfil;
    }

    private void darPerfil(UUID usuario, UUID entidad, UUID perfil) {
        jdbc.update("""
                INSERT INTO membresia_perfil (membresia_id, perfil_id, entidad_id)
                SELECT m.id, ?, m.entidad_id FROM membresia m WHERE m.usuario_id = ? AND m.entidad_id = ?""",
                perfil, usuario, entidad);
    }

    private Navegador hermanoCon(UUID entidad, String hermanoId) throws Exception {
        Persona persona = Persona.nueva("Hermano " + hermanoId.substring(0, 8), "hermano");
        hermanoConPersona(persona, entidad, hermanoId);
        return entrar(persona, entidad);
    }

    private UUID hermanoConPersona(Persona persona, UUID entidad, String hermanoId) {
        UUID usuario = datos.usuarioEn(persona, entidad);
        datos.perfil(usuario, entidad, "HERMANO");
        jdbc.update("UPDATE membresia SET hermano_id = ? WHERE usuario_id = ? AND entidad_id = ?",
                UUID.fromString(hermanoId), usuario, entidad);
        return usuario;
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
