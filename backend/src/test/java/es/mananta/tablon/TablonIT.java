package es.mananta.tablon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;
import es.mananta.comun.ficheros.MuestrasFicheros;

/** Tablón de anuncios: gestión, visibilidad en el portal, aviso por correo y adjuntos (S21). */
class TablonIT extends PruebaAccesoCruzado {

    private static final String ANUNCIOS = "/api/tablon/anuncios";
    private static final String PORTAL = "/api/portal/tablon";
    private static final String HERMANOS = "/api/censo/hermanos";

    private Navegador secretariaA;
    private Navegador secretariaB;
    private Navegador censoA;
    private Navegador censoB;

    @BeforeEach
    void preparar() throws Exception {
        AUTH.olvidarFallos();
        secretariaA = personaCon(entidadA, "TABLON:EDITAR");
        secretariaB = personaCon(entidadB, "TABLON:EDITAR");
        censoA = personaCon(entidadA, "CENSO:EDITAR");
        censoB = personaCon(entidadB, "CENSO:EDITAR");
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void unAnuncioDirigidoAUnaSeleccionNoLoVeNadieMas() throws Exception {
        UUID junta = perfilNuevo(entidadA, "Junta de gobierno");
        String elegido = hermano(censoA, "Elegido", null);
        String otro = hermano(censoA, "Otro", null);
        String deJunta = hermano(censoA, "Vocal", null);
        Navegador hermanoElegido = hermanoCon(entidadA, elegido);
        Navegador otroHermano = hermanoCon(entidadA, otro);
        Persona vocal = Persona.nueva("Vocal", "hermano");
        UUID usuarioVocal = hermanoConPersona(vocal, entidadA, deJunta);
        darPerfil(usuarioVocal, entidadA, junta);
        Navegador elVocal = entrar(vocal, entidadA);

        String anuncio = crear(secretariaA, "Reunión de junta", "SELECCION", List.of(junta.toString()), List.of(elegido));
        String fichero = adjuntar(secretariaA, anuncio, "orden.pdf");
        publicar(secretariaA, anuncio, false);
        String aTodos = crear(secretariaA, "Para todos", "TODOS", List.of(), List.of());
        publicar(secretariaA, aTodos, false);

        assertThat(titulos(hermanoElegido)).containsExactly("Para todos", "Reunión de junta");
        assertThat(titulos(elVocal)).containsExactly("Para todos", "Reunión de junta");
        assertThat(titulos(otroHermano)).containsExactly("Para todos");
        assertThat(estado(hermanoElegido.hacer(get(PORTAL + "/" + anuncio)))).isEqualTo(200);
        assertThat(estado(hermanoElegido.hacer(get(PORTAL + "/" + anuncio + "/adjuntos/" + fichero)))).isEqualTo(200);

        // El otro hermano no lo ve ni por id ni adivinando el adjunto, y la respuesta es la de algo inexistente.
        String esperado = null;
        for (String ruta : List.of("/" + anuncio, "/" + anuncio + "/adjuntos/" + fichero, "/" + UUID.randomUUID(),
                "/" + aTodos + "/adjuntos/" + fichero)) {
            MvcResult resultado = otroHermano.hacer(get(PORTAL + ruta));
            assertThat(estado(resultado)).as(ruta).isEqualTo(404);
            String cuerpo = cuerpo(resultado).replaceAll("\"instance\":\"[^\"]*\"", "");
            if (esperado == null) {
                esperado = cuerpo;
            }
            assertThat(cuerpo).as(ruta).isEqualTo(esperado);
        }

        // Los perfiles se resuelven al consultar: dar el cargo hace que lo vea; quitarlo, que deje de verlo.
        UUID usuarioOtro = jdbc.queryForObject("SELECT usuario_id FROM membresia WHERE hermano_id = ?", UUID.class,
                UUID.fromString(otro));
        darPerfil(usuarioOtro, entidadA, junta);
        assertThat(titulos(otroHermano)).contains("Reunión de junta");
        jdbc.update("DELETE FROM membresia_perfil WHERE perfil_id = ? AND membresia_id IN "
                + "(SELECT id FROM membresia WHERE usuario_id = ?)", junta, usuarioOtro);
        assertThat(titulos(otroHermano)).doesNotContain("Reunión de junta");

        // Un parámetro del navegador no cambia nada.
        assertThat(estado(otroHermano.hacer(get(PORTAL + "/" + anuncio).param("hermanoId", elegido)))).isEqualTo(404);
    }

    // --- Acceso cruzado --------------------------------------------------------------------------

    @Test
    void losAnunciosDeUnaEntidadNoSeVenNiSeTocanDesdeOtra() throws Exception {
        String hermanoA = hermano(censoA, "DeA", null);
        String hermanoB = hermano(censoB, "DeB", null);
        UUID perfilA = perfilNuevo(entidadA, "Cargo A");
        String anuncio = crear(secretariaA, "Solo de A", "TODOS", List.of(), List.of());
        String fichero = adjuntar(secretariaA, anuncio, "a.pdf");
        publicar(secretariaA, anuncio, false);
        Navegador enB = hermanoCon(entidadB, hermanoB);

        assertThat(titulos(enB)).doesNotContain("Solo de A");
        assertThat(estado(enB.hacer(get(PORTAL + "/" + anuncio)))).isEqualTo(404);
        assertThat(estado(enB.hacer(get(PORTAL + "/" + anuncio + "/adjuntos/" + fichero)))).isEqualTo(404);

        String datos = cuerpoAnuncio("Cambiado", "TODOS", List.of(), List.of());
        for (MvcResult resultado : List.of(
                secretariaB.hacer(get(ANUNCIOS + "/" + anuncio)),
                secretariaB.hacer(get(ANUNCIOS + "/" + anuncio + "/alcance")),
                secretariaB.hacer(get(ANUNCIOS + "/" + anuncio + "/adjuntos/" + fichero)),
                secretariaB.hacerConCsrf(json(put(ANUNCIOS + "/" + anuncio), datos)),
                secretariaB.hacerConCsrf(json(post(ANUNCIOS + "/" + anuncio + "/publicar"), "{\"avisar\": true}")),
                secretariaB.hacerConCsrf(post(ANUNCIOS + "/" + anuncio + "/retirar")),
                secretariaB.hacerConCsrf(delete(ANUNCIOS + "/" + anuncio + "/adjuntos/" + fichero)),
                secretariaB.hacerConCsrf(delete(ANUNCIOS + "/" + anuncio)))) {
            assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(404);
        }
        assertThat((List<String>) JsonPath.read(cuerpo(secretariaB.hacer(get(ANUNCIOS))), "$.elementos[*].id"))
                .doesNotContain(anuncio);
        assertThat((String) JsonPath.read(cuerpo(secretariaA.hacer(get(ANUNCIOS + "/" + anuncio))), "$.titulo"))
                .isEqualTo("Solo de A");

        // B no puede dirigir un anuncio a un perfil o un hermano de A.
        MvcResult conPerfil = secretariaB.hacerConCsrf(json(post(ANUNCIOS),
                cuerpoAnuncio("X", "SELECCION", List.of(perfilA.toString()), List.of())));
        assertThat(estado(conPerfil)).isEqualTo(422);
        assertThat(campo(conPerfil)).isEqualTo("perfiles");
        MvcResult conHermano = secretariaB.hacerConCsrf(json(post(ANUNCIOS),
                cuerpoAnuncio("X", "SELECCION", List.of(), List.of(hermanoA))));
        assertThat(estado(conHermano)).isEqualTo(422);
        assertThat(campo(conHermano)).isEqualTo("hermanos");
        // Ni encontrarlo en la búsqueda de destinatarios.
        assertThat((List<?>) JsonPath.read(cuerpo(secretariaB.hacer(get("/api/tablon/destinatarios/hermanos")
                .param("buscar", "DeA"))), "$")).isEmpty();
    }

    @Test
    void conVariasEntidadesElPortalMuestraSoloLasDeLaActiva() throws Exception {
        String enA = crear(secretariaA, "Anuncio de A", "TODOS", List.of(), List.of());
        publicar(secretariaA, enA, false);
        String enB = crear(secretariaB, "Anuncio de B", "TODOS", List.of(), List.of());
        publicar(secretariaB, enB, false);
        Persona persona = Persona.nueva("En dos entidades", "hermano");
        datos.usuarioEn(persona, entidadA, entidadB);
        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(persona);

        cambiarEntidad(navegador, entidadA);
        assertThat(titulos(navegador)).contains("Anuncio de A").doesNotContain("Anuncio de B");
        assertThat(estado(navegador.hacer(get(PORTAL + "/" + enB)))).isEqualTo(404);
        cambiarEntidad(navegador, entidadB);
        assertThat(titulos(navegador)).contains("Anuncio de B").doesNotContain("Anuncio de A");
    }

    // --- Estados y caducidad ---------------------------------------------------------------------

    @Test
    void borradoresRetiradosYCaducadosNoSeVenEnElPortal() throws Exception {
        Navegador hermano = hermanoCon(entidadA, hermano(censoA, "Lector", null));
        String borrador = crear(secretariaA, "Borrador", "TODOS", List.of(), List.of());
        String retirado = crear(secretariaA, "Retirado", "TODOS", List.of(), List.of());
        publicar(secretariaA, retirado, false);
        assertThat(estado(secretariaA.hacerConCsrf(post(ANUNCIOS + "/" + retirado + "/retirar")))).isEqualTo(200);
        String caducaHoy = crear(secretariaA, "Caduca hoy", "TODOS", List.of(), List.of());
        publicar(secretariaA, caducaHoy, false);
        String caducado = crear(secretariaA, "Caducado", "TODOS", List.of(), List.of());
        publicar(secretariaA, caducado, false);
        LocalDate hoy = LocalDate.now(ZoneId.of("Europe/Madrid"));
        jdbc.update("UPDATE anuncio SET caduca_el = ? WHERE id = ?", hoy, UUID.fromString(caducaHoy));
        jdbc.update("UPDATE anuncio SET caduca_el = ? WHERE id = ?", hoy.minusDays(1), UUID.fromString(caducado));

        assertThat(titulos(hermano)).containsExactly("Caduca hoy");
        for (String id : List.of(borrador, retirado, caducado)) {
            assertThat(estado(hermano.hacer(get(PORTAL + "/" + id)))).as(id).isEqualTo(404);
        }
        assertThat((List<String>) JsonPath.read(cuerpo(secretariaA.hacer(get(ANUNCIOS).param("estado", "CADUCADOS"))),
                "$.elementos[*].titulo")).containsExactly("Caducado");
        assertThat((List<String>) JsonPath.read(cuerpo(secretariaA.hacer(get(ANUNCIOS).param("estado", "VIGENTES"))),
                "$.elementos[*].titulo")).containsExactly("Caduca hoy");
        assertThat((List<String>) JsonPath.read(cuerpo(secretariaA.hacer(get(ANUNCIOS).param("estado", "BORRADORES"))),
                "$.elementos[*].titulo")).containsExactly("Borrador");
        assertThat((List<String>) JsonPath.read(cuerpo(secretariaA.hacer(get(ANUNCIOS).param("estado", "RETIRADOS"))),
                "$.elementos[*].titulo")).containsExactly("Retirado");

        // Publicar uno caducado no se puede; retirar uno que no está publicado tampoco.
        assertThat(estado(secretariaA.hacerConCsrf(post(ANUNCIOS + "/" + caducado + "/retirar")))).isEqualTo(200);
        MvcResult republicar = secretariaA.hacerConCsrf(json(post(ANUNCIOS + "/" + caducado + "/publicar"), "{}"));
        assertThat(estado(republicar)).isEqualTo(422);
        assertThat(error(republicar)).isEqualTo("caducado");
        assertThat(error(secretariaA.hacerConCsrf(post(ANUNCIOS + "/" + borrador + "/retirar"))))
                .isEqualTo("estado_no_valido");
        assertThat(error(secretariaA.hacerConCsrf(json(post(ANUNCIOS + "/" + caducaHoy + "/publicar"), "{}"))))
                .isEqualTo("estado_no_valido");

        // Un retirado se vuelve a publicar y se ve otra vez.
        assertThat(estado(secretariaA.hacerConCsrf(json(post(ANUNCIOS + "/" + retirado + "/publicar"), "{}"))))
                .isEqualTo(200);
        assertThat(titulos(hermano)).contains("Retirado");
    }

    @Test
    void soloSeBorranLosBorradoresYConSusAdjuntos() throws Exception {
        String borrador = crear(secretariaA, "Borrador", "TODOS", List.of(), List.of());
        String fichero = adjuntar(secretariaA, borrador, "a.pdf");
        String publicado = crear(secretariaA, "Publicado", "TODOS", List.of(), List.of());
        publicar(secretariaA, publicado, false);

        MvcResult noBorra = secretariaA.hacerConCsrf(delete(ANUNCIOS + "/" + publicado));
        assertThat(estado(noBorra)).isEqualTo(409);
        assertThat(error(noBorra)).isEqualTo("anuncio_publicado");
        assertThat(estado(secretariaA.hacerConCsrf(delete(ANUNCIOS + "/" + borrador)))).isEqualTo(204);
        assertThat(estado(secretariaA.hacer(get(ANUNCIOS + "/" + borrador)))).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fichero WHERE id = ?", Long.class, UUID.fromString(fichero)))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE accion = 'anuncio.borrar' AND recurso_id = ?",
                Long.class, borrador)).isEqualTo(1);
    }

    // --- Aviso por correo ------------------------------------------------------------------------

    @Test
    void elAvisoSaleUnaSolaVezYUnCorreoPorDireccion() throws Exception {
        UUID junta = perfilNuevo(entidadA, "Junta");
        String conCorreo = hermano(censoA, "ConCorreo", "elegido@ejemplo.org");
        String sinCorreo = hermano(censoA, "SinCorreo", null);
        // Está en la selección como hermano y además tiene el cargo: un solo correo.
        Persona persona = Persona.nueva("Elegido", "hermano");
        UUID usuario = hermanoConPersona(persona, entidadA, conCorreo);
        darPerfil(usuario, entidadA, junta);
        // Con el cargo pero sin ficha: al correo de su cuenta.
        Persona sinFicha = Persona.nueva("Sin ficha", "hermano");
        UUID usuarioSinFicha = datos.usuarioEn(sinFicha, entidadA);
        darPerfil(usuarioSinFicha, entidadA, junta);

        String anuncio = crear(secretariaA, "Con aviso", "SELECCION", List.of(junta.toString()),
                List.of(conCorreo, sinCorreo));
        String alcance = cuerpo(secretariaA.hacer(get(ANUNCIOS + "/" + anuncio + "/alcance")));
        assertThat((Integer) JsonPath.read(alcance, "$.personas")).isEqualTo(3);
        assertThat((Integer) JsonPath.read(alcance, "$.correos")).isEqualTo(2);

        long antes = correosDeAnuncio();
        String publicado = publicar(secretariaA, anuncio, true);
        assertThat((Object) JsonPath.read(publicado, "$.avisoEnviadoEn")).isNotNull();
        assertThat(correosDeAnuncio() - antes).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT destinatario FROM correo_saliente WHERE entidad_id = ? AND asunto LIKE 'Nuevo anuncio%'",
                String.class, entidadA)).containsExactlyInAnyOrder("elegido@ejemplo.org", sinFicha.email().toLowerCase());
        // El correo lleva el texto sin formato y el enlace al portal, nunca HTML del usuario.
        String html = jdbc.queryForObject("SELECT cuerpo_html FROM correo_saliente WHERE destinatario = 'elegido@ejemplo.org'",
                String.class);
        assertThat(html).contains("Con aviso").doesNotContain("<script");

        // Corregir, retirar y volver a publicar con aviso no reenvía.
        assertThat(estado(secretariaA.hacerConCsrf(json(put(ANUNCIOS + "/" + anuncio),
                cuerpoAnuncio("Con aviso corregido", "SELECCION", List.of(junta.toString()), List.of(conCorreo))))))
                .isEqualTo(200);
        secretariaA.hacerConCsrf(post(ANUNCIOS + "/" + anuncio + "/retirar"));
        publicar(secretariaA, anuncio, true);
        assertThat(correosDeAnuncio() - antes).isEqualTo(2);

        // Sin aviso, ninguno.
        String sinAviso = crear(secretariaA, "Sin aviso", "TODOS", List.of(), List.of());
        publicar(secretariaA, sinAviso, false);
        assertThat(correosDeAnuncio() - antes).isEqualTo(2);
    }

    @Test
    void dosPublicacionesALaVezEnvianUnSoloAviso() throws Exception {
        hermano(censoA, "Uno", "uno@ejemplo.org");
        hermano(censoA, "Dos", "dos@ejemplo.org");
        String anuncio = crear(secretariaA, "A la vez", "TODOS", List.of(), List.of());
        long antes = correosDeAnuncio();

        ExecutorService hilos = Executors.newFixedThreadPool(2);
        try {
            List<Callable<Integer>> tareas = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                tareas.add(() -> estado(secretariaA.hacerConCsrf(json(post(ANUNCIOS + "/" + anuncio + "/publicar"),
                        "{\"avisar\": true}"))));
            }
            List<Integer> estados = new ArrayList<>();
            for (Future<Integer> f : hilos.invokeAll(tareas)) {
                estados.add(f.get());
            }
            assertThat(estados).containsExactlyInAnyOrder(200, 409);
        } finally {
            hilos.shutdown();
        }
        assertThat(correosDeAnuncio() - antes).isEqualTo(2);
    }

    // --- Validaciones, saneado y adjuntos --------------------------------------------------------

    @Test
    void elTextoSeSaneaYLosDatosSeValidan() throws Exception {
        MvcResult creado = secretariaA.hacerConCsrf(json(post(ANUNCIOS), """
                {"titulo": "Saneado", "destino": "TODOS",
                 "cuerpoHtml": "<p onclick=\\"x()\\">Hola <strong>hermanos</strong><script>alert(1)</script></p><a href=\\"javascript:alert(1)\\">mal</a><a href=\\"https://ejemplo.org\\">bien</a><iframe src=\\"https://x\\"></iframe>"}"""));
        assertThat(estado(creado)).as(cuerpo(creado)).isEqualTo(201);
        String html = JsonPath.read(cuerpo(creado), "$.cuerpoHtml");
        assertThat(html).contains("<strong>hermanos</strong>").contains("href=\"https://ejemplo.org\"")
                .contains("noopener").doesNotContain("script").doesNotContain("onclick").doesNotContain("javascript")
                .doesNotContain("iframe");

        for (String[] caso : List.of(
                new String[] {"{\"titulo\": \"\", \"destino\": \"TODOS\", \"cuerpoHtml\": \"<p>x</p>\"}", "titulo"},
                new String[] {"{\"titulo\": \"T\", \"destino\": \"TODOS\", \"cuerpoHtml\": \"<script>x</script>\"}", "cuerpoHtml"},
                new String[] {"{\"titulo\": \"T\", \"destino\": \"SELECCION\", \"cuerpoHtml\": \"<p>x</p>\"}", "destino"},
                new String[] {"{\"titulo\": \"T\", \"destino\": \"TODOS\", \"cuerpoHtml\": \"<p>x</p>\", \"caducaEl\": \"2020-01-01\"}", "caducaEl"},
                new String[] {"{\"titulo\": \"T\", \"destino\": \"SELECCION\", \"cuerpoHtml\": \"<p>x</p>\", \"perfiles\": [\"" + UUID.randomUUID() + "\"]}", "perfiles"})) {
            MvcResult resultado = secretariaA.hacerConCsrf(json(post(ANUNCIOS), caso[0]));
            assertThat(estado(resultado)).as(caso[0]).isEqualTo(422);
            assertThat(campo(resultado)).as(caso[0]).isEqualTo(caso[1]);
        }

        // Un hermano de baja no se puede elegir.
        String deBaja = hermano(censoA, "DeBaja", null);
        assertThat(estado(censoA.hacerConCsrf(json(post(HERMANOS + "/" + deBaja + "/baja"),
                "{\"motivo\": \"VOLUNTARIA\"}")))).isEqualTo(200);
        MvcResult conBaja = secretariaA.hacerConCsrf(json(post(ANUNCIOS),
                cuerpoAnuncio("T", "SELECCION", List.of(), List.of(deBaja))));
        assertThat(campo(conBaja)).isEqualTo("hermanos");
    }

    @Test
    void comoMuchoCincoAdjuntosDeTiposPermitidos() throws Exception {
        String anuncio = crear(secretariaA, "Con adjuntos", "TODOS", List.of(), List.of());
        for (int i = 1; i <= 5; i++) {
            adjuntar(secretariaA, anuncio, "doc" + i + ".pdf");
        }
        MvcResult sexto = subir(secretariaA, anuncio, "doc6.pdf", MuestrasFicheros.pdf());
        assertThat(estado(sexto)).isEqualTo(409);
        assertThat(error(sexto)).isEqualTo("max_adjuntos");

        String otro = crear(secretariaA, "Ejecutable", "TODOS", List.of(), List.of());
        MvcResult malo = subir(secretariaA, otro, "factura.pdf", MuestrasFicheros.ejecutable());
        assertThat(estado(malo)).isEqualTo(422);
        assertThat(error(malo)).isEqualTo("tipo_fichero_no_permitido");

        String detalle = cuerpo(secretariaA.hacer(get(ANUNCIOS + "/" + anuncio)));
        List<String> adjuntos = JsonPath.read(detalle, "$.adjuntos[*].id");
        assertThat(adjuntos).hasSize(5);
        MvcResult quitado = secretariaA.hacerConCsrf(delete(ANUNCIOS + "/" + anuncio + "/adjuntos/" + adjuntos.get(0)));
        assertThat((List<?>) JsonPath.read(cuerpo(quitado), "$.adjuntos")).hasSize(4);
        MvcResult descarga = secretariaA.hacer(get(ANUNCIOS + "/" + anuncio + "/adjuntos/" + adjuntos.get(1)));
        assertThat(estado(descarga)).isEqualTo(200);
        assertThat(descarga.getResponse().getHeader("Content-Disposition")).contains("attachment");
    }

    // --- Autorización ----------------------------------------------------------------------------

    @Test
    void conVerSeConsultaPeroNoSeEscribeYSinPermisoNiSeConsulta() throws Exception {
        String anuncio = crear(secretariaA, "Visible", "TODOS", List.of(), List.of());
        Navegador lector = personaCon(entidadA, "TABLON:VER");
        assertThat(estado(lector.hacer(get(ANUNCIOS)))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(ANUNCIOS + "/" + anuncio)))).isEqualTo(200);
        assertThat(estado(lector.hacerConCsrf(json(post(ANUNCIOS),
                cuerpoAnuncio("X", "TODOS", List.of(), List.of()))))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(post(ANUNCIOS + "/" + anuncio + "/publicar"), "{}")))).isEqualTo(403);
        assertThat(estado(lector.hacer(get("/api/tablon/destinatarios/perfiles")))).isEqualTo(403);

        // Sin permiso en el tablón: no entra en Gestión, pero su portal sí funciona.
        assertThat(estado(censoA.hacer(get(ANUNCIOS)))).isEqualTo(403);
        assertThat(estado(censoA.hacer(get(PORTAL)))).isEqualTo(200);
    }

    @Test
    void conLaEntidadEnSoloLecturaNoSePublica() throws Exception {
        String anuncio = crear(secretariaA, "Bloqueado", "TODOS", List.of(), List.of());
        datos.estadoEntidad(entidadA, "SOLO_LECTURA");
        try {
            MvcResult resultado = secretariaA.hacerConCsrf(json(post(ANUNCIOS + "/" + anuncio + "/publicar"), "{}"));
            assertThat(estado(resultado)).isEqualTo(409);
            assertThat(error(resultado)).isEqualTo("entidad_solo_lectura");
            assertThat(estado(secretariaA.hacer(get(ANUNCIOS + "/" + anuncio)))).isEqualTo(200);
        } finally {
            datos.estadoEntidad(entidadA, "ACTIVA");
        }
    }

    // --- Utilidades ------------------------------------------------------------------------------

    private String crear(Navegador navegador, String titulo, String destino, List<String> perfiles,
            List<String> hermanos) throws Exception {
        MvcResult resultado = navegador.hacerConCsrf(json(post(ANUNCIOS), cuerpoAnuncio(titulo, destino, perfiles, hermanos)));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(201);
        return JsonPath.read(cuerpo(resultado), "$.id");
    }

    private static String cuerpoAnuncio(String titulo, String destino, List<String> perfiles, List<String> hermanos) {
        return """
                {"titulo": "%s", "destino": "%s", "cuerpoHtml": "<p>Texto de <strong>%s</strong></p>",
                 "perfiles": [%s], "hermanos": [%s]}""".formatted(titulo, destino, titulo, comillas(perfiles),
                comillas(hermanos));
    }

    private static String comillas(List<String> ids) {
        return String.join(", ", ids.stream().map(id -> "\"" + id + "\"").toList());
    }

    private String publicar(Navegador navegador, String anuncio, boolean avisar) throws Exception {
        MvcResult resultado = navegador.hacerConCsrf(json(post(ANUNCIOS + "/" + anuncio + "/publicar"),
                "{\"avisar\": " + avisar + "}"));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(200);
        return cuerpo(resultado);
    }

    private String adjuntar(Navegador navegador, String anuncio, String nombre) throws Exception {
        MvcResult resultado = subir(navegador, anuncio, nombre, MuestrasFicheros.pdf());
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(200);
        List<String> ids = JsonPath.read(cuerpo(resultado), "$.adjuntos[*].id");
        return ids.get(ids.size() - 1);
    }

    private static MvcResult subir(Navegador navegador, String anuncio, String nombre, byte[] contenido) throws Exception {
        return navegador.hacerConCsrf(multipart(ANUNCIOS + "/" + anuncio + "/adjuntos")
                .file(new MockMultipartFile("fichero", nombre, "application/octet-stream", contenido)));
    }

    private static List<String> titulos(Navegador navegador) throws Exception {
        MvcResult resultado = navegador.hacer(get(PORTAL));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(200);
        return JsonPath.read(cuerpo(resultado), "$.elementos[*].titulo");
    }

    private String hermano(Navegador navegador, String nombre, String email) throws Exception {
        String extra = email == null ? "" : ", \"email\": \"" + email + "\"";
        MvcResult resultado = navegador.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba"%s}""".formatted(nombre, extra)));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(201);
        return JsonPath.read(cuerpo(resultado), "$.id");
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

    /** Persona con acceso (perfil Hermano) vinculada a la ficha. */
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

    private static void cambiarEntidad(Navegador navegador, UUID entidad) throws Exception {
        MvcResult cambio = navegador.hacerConCsrf(json(put("/api/yo/entidad-activa"),
                "{\"entidadId\": \"" + entidad + "\"}"));
        assertThat(estado(cambio)).as(cuerpo(cambio)).isEqualTo(200);
    }

    private long correosDeAnuncio() {
        return jdbc.queryForObject("""
                SELECT count(*) FROM auditoria WHERE accion = 'correo.encolar' AND entidad_id = ?
                   AND detalle ->> 'plantilla' = 'anuncio'""", Long.class, entidadA);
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
        String cuerpo = cuerpo(resultado);
        List<String> campos = JsonPath.read(cuerpo, "$..campo");
        return campos.isEmpty() ? null : campos.get(0);
    }
}
