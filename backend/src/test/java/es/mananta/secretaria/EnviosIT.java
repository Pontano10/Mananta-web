package es.mananta.secretaria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;
import es.mananta.comun.ficheros.MuestrasFicheros;

/** Envíos con enlace seguro: caducidad, revocación, acceso cruzado, límites e idempotencia (S26). */
@TestPropertySource(properties = "mananta.url-publica=https://mananta.test")
class EnviosIT extends PruebaAccesoCruzado {

    private static final String ENVIOS = "/api/secretaria/envios";
    private static final String CONSULTAR = "/api/enlaces/consultar";
    private static final String DESCARGAR = "/api/enlaces/descargar";
    private static final String CONVOCATORIAS = "/api/secretaria/convocatorias";
    private static final String ACTAS = "/api/secretaria/actas";
    private static final String HERMANOS = "/api/censo/hermanos";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final Pattern TOKEN = Pattern.compile("enlace#([A-Za-z0-9_-]{43})");

    private Navegador secretariaA;
    private Navegador secretariaB;
    private Navegador censoA;
    private String juntaA;
    private String hoy;
    private String acta;
    private String documento;

    @BeforeEach
    void preparar() throws Exception {
        AUTH.olvidarFallos();
        secretariaA = personaCon(entidadA, "SECRETARIA:EDITAR", "DOCUMENTOS:EDITAR");
        secretariaB = personaCon(entidadB, "SECRETARIA:EDITAR", "DOCUMENTOS:EDITAR");
        censoA = personaCon(entidadA, "CENSO:EDITAR");
        juntaA = actoNuevo(entidadA, "Junta ordinaria");
        hoy = LocalDate.now(MADRID).toString();
        acta = actaAprobada(secretariaA, censoA, juntaA);
        documento = documentoNuevo(secretariaA, "Estatutos");
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void unEnlaceCaducadoORevocadoRespondeIgualQueUnoInexistente() throws Exception {
        String conCorreo = hermano(censoA, "ConCorreo", "con@mananta.test");
        String envio = enviar(secretariaA, UUID.randomUUID(), List.of(conCorreo), 5);
        String token = tokenDe("con@mananta.test");

        MvcResult vigente = consultar(token);
        assertThat(estado(vigente)).as(cuerpo(vigente)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(vigente), "$.nombre")).isEqualTo("ConCorreo");
        assertThat((List<?>) JsonPath.read(cuerpo(vigente), "$.elementos")).hasSize(2);
        assertThat(vigente.getResponse().getHeader("Cache-Control")).contains("no-store");

        MvcResult inexistente = consultar("A".repeat(43));
        assertThat(estado(inexistente)).isEqualTo(404);
        assertThat(error(inexistente)).isEqualTo("enlace_no_disponible");
        String respuestaTipo = cuerpo(inexistente);

        // Caducado: el día siguiente a la caducidad.
        jdbc.update("UPDATE envio_destinatario SET caduca_el = ? WHERE envio_id = ?",
                LocalDate.now(MADRID).minusDays(1), UUID.fromString(envio));
        assertSinCambios(consultar(token), respuestaTipo);
        assertSinCambios(descargar(token, 1), respuestaTipo);
        jdbc.update("UPDATE envio_destinatario SET caduca_el = ? WHERE envio_id = ?",
                LocalDate.now(MADRID).plusDays(3), UUID.fromString(envio));
        assertThat(estado(consultar(token))).isEqualTo(200);

        // Revocado.
        MvcResult revocar = secretariaA.hacerConCsrf(post(ENVIOS + "/" + envio + "/revocar"));
        assertThat(estado(revocar)).as(cuerpo(revocar)).isEqualTo(200);
        assertSinCambios(consultar(token), respuestaTipo);
        assertSinCambios(descargar(token, 1), respuestaTipo);
        assertThat(error(secretariaA.hacerConCsrf(post(ENVIOS + "/" + envio + "/revocar")))).isEqualTo("revocado");
        // Mal formado: lo mismo.
        assertSinCambios(consultar("no-es-un-token"), respuestaTipo);
        assertSinCambios(consultar(null), respuestaTipo);
    }

    @Test
    void elDestinatarioDescargaActaYDocumentoYQuedaRegistrado() throws Exception {
        String hermano = hermano(censoA, "Receptor", "recibe@mananta.test");
        String envio = enviar(secretariaA, UUID.randomUUID(), List.of(hermano), 30);
        String token = tokenDe("recibe@mananta.test");
        assertThat(estado(consultar(token))).isEqualTo(200);

        MvcResult pdfActa = descargar(token, 1);
        assertThat(estado(pdfActa)).isEqualTo(200);
        assertThat(pdfActa.getResponse().getContentType()).isEqualTo("application/pdf");
        assertThat(pdfActa.getResponse().getHeader("Content-Disposition")).contains("attachment");
        MvcResult pdfDocumento = descargar(token, 2);
        assertThat(estado(pdfDocumento)).isEqualTo(200);
        assertThat(pdfDocumento.getResponse().getContentAsByteArray()).isEqualTo(MuestrasFicheros.pdf());
        assertThat(estado(descargar(token, 3))).isEqualTo(404);

        String detalle = cuerpo(secretariaA.hacer(get(ENVIOS + "/" + envio)));
        assertThat((Integer) JsonPath.read(detalle, "$.destinatarios[0].consultas")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(detalle, "$.destinatarios[0].descargas")).isEqualTo(2);
        assertThat((String) JsonPath.read(detalle, "$.destinatarios[0].primerAcceso")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM envio_acceso WHERE entidad_id = ?", Long.class, entidadA))
                .isEqualTo(3);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM auditoria WHERE accion IN ('envio.consultar', 'envio.descargar') AND entidad_id = ?",
                Long.class, entidadA)).isEqualTo(3);
    }

    @Test
    void soloSeGuardaElHashDelTokenYElCorreoLoLleva() throws Exception {
        String hermano = hermano(censoA, "Hash", "hash@mananta.test");
        enviar(secretariaA, UUID.randomUUID(), List.of(hermano), 30);
        String token = tokenDe("hash@mananta.test");
        assertThat(token).hasSize(43);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM envio_destinatario WHERE token_hash = sha256(?::bytea)",
                Long.class, token)).isEqualTo(1);
        // El token en claro no está en ninguna tabla de envíos ni en la auditoría.
        for (String tabla : List.of("envio", "envio_elemento", "envio_destinatario", "envio_acceso", "auditoria")) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + tabla + " t WHERE t::text LIKE ?", Long.class,
                    "%" + token + "%")).as(tabla).isZero();
        }
    }

    // --- Contenido -------------------------------------------------------------------------------

    @Test
    void elActaSeSirveConSuDiligenciaYElDocumentoEnLaVersionEnviada() throws Exception {
        String hermano = hermano(censoA, "Version", "version@mananta.test");
        enviar(secretariaA, UUID.randomUUID(), List.of(hermano), 30);
        String token = tokenDe("version@mananta.test");
        byte[] antes = descargar(token, 1).getResponse().getContentAsByteArray();

        // Una diligencia nueva cambia el PDF vigente del acta.
        MvcResult diligencia = secretariaA.hacerConCsrf(json(post("/api/secretaria/actas/" + acta + "/diligencias"),
                "{\"texto\": \"Se corrige un error de transcripción.\"}"));
        assertThat(estado(diligencia)).as(cuerpo(diligencia)).isIn(200, 201);
        byte[] despues = descargar(token, 1).getResponse().getContentAsByteArray();
        assertThat(despues).isNotEqualTo(antes);

        // Una versión nueva del documento no cambia lo enviado.
        MvcResult version = secretariaA.hacerConCsrf(multipart("/api/documentos/" + documento + "/versiones")
                .file(new MockMultipartFile("fichero", "v2.png", "application/octet-stream", MuestrasFicheros.png())));
        assertThat(estado(version)).as(cuerpo(version)).isEqualTo(200);
        MvcResult enviado = descargar(token, 2);
        assertThat(enviado.getResponse().getContentType()).isEqualTo("application/pdf");

        // Borrar el documento: el elemento ya no está disponible.
        assertThat(estado(secretariaA.hacerConCsrf(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/documentos/" + documento))))
                .isEqualTo(204);
        MvcResult vista = consultar(token);
        assertThat((Boolean) JsonPath.read(cuerpo(vista), "$.elementos[1].disponible")).isFalse();
        assertThat(estado(descargar(token, 2))).isEqualTo(404);
    }

    @Test
    void unBorradorDeActaNoSePuedeEnviar() throws Exception {
        String borrador = actaBorrador(secretariaA, censoA, actoNuevo(entidadA, "Otra junta"));
        String hermano = hermano(censoA, "Borrador", "borrador@mananta.test");
        MvcResult r = secretariaA.hacerConCsrf(json(post(ENVIOS), cuerpoEnvio(UUID.randomUUID(),
                List.of(elemento("ACTA", borrador)), List.of(hermano), 5)));
        assertThat(estado(r)).isEqualTo(422);
        assertThat(error(r)).isEqualTo("acta_no_aprobada");
    }

    // --- Destinatarios ---------------------------------------------------------------------------

    @Test
    void soloRecibenLosHermanosActivosConCorreoYLaBajaInvalidaElEnlace() throws Exception {
        String conCorreo = hermano(censoA, "ConCorreo", "uno@mananta.test");
        String sinCorreo = hermano(censoA, "SinCorreo", null);
        String alcance = cuerpo(secretariaA.hacerConCsrf(json(post(ENVIOS + "/alcance"),
                "{\"destino\": \"SELECCION\", \"hermanos\": [\"" + conCorreo + "\", \"" + sinCorreo + "\"]}")));
        assertThat((Integer) JsonPath.read(alcance, "$.hermanos")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(alcance, "$.conCorreo")).isEqualTo(1);
        assertThat((List<?>) JsonPath.read(alcance, "$.sinCorreo")).hasSize(1);

        enviar(secretariaA, UUID.randomUUID(), List.of(conCorreo, sinCorreo), 5);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM envio_destinatario WHERE entidad_id = ?", Long.class,
                entidadA)).isEqualTo(1);
        String token = tokenDe("uno@mananta.test");
        assertThat(estado(consultar(token))).isEqualTo(200);

        assertThat(estado(censoA.hacerConCsrf(json(post(HERMANOS + "/" + conCorreo + "/baja"),
                "{\"motivo\": \"VOLUNTARIA\"}")))).isEqualTo(200);
        assertThat(error(consultar(token))).isEqualTo("enlace_no_disponible");
    }

    @Test
    void sinNingunCorreoNoSeEnvia() throws Exception {
        String sinCorreo = hermano(censoA, "SinCorreo", null);
        MvcResult r = secretariaA.hacerConCsrf(json(post(ENVIOS), cuerpoEnvio(UUID.randomUUID(),
                elementos(), List.of(sinCorreo), 5)));
        assertThat(estado(r)).isEqualTo(422);
    }

    @Test
    void unaEntidadSuspendidaNoDejaAbrirSusEnlaces() throws Exception {
        String hermano = hermano(censoA, "Suspendida", "susp@mananta.test");
        enviar(secretariaA, UUID.randomUUID(), List.of(hermano), 5);
        String token = tokenDe("susp@mananta.test");
        jdbc.update("UPDATE entidad SET estado = 'SUSPENDIDA' WHERE id = ?", entidadA);
        try {
            assertThat(error(consultar(token))).isEqualTo("enlace_no_disponible");
        } finally {
            jdbc.update("UPDATE entidad SET estado = 'ACTIVA' WHERE id = ?", entidadA);
        }
    }

    // --- Reenviar --------------------------------------------------------------------------------

    @Test
    void reenviarRevocaElEnlaceAnteriorYDaUnoNuevo() throws Exception {
        String hermano = hermano(censoA, "Reenvio", "reenvio@mananta.test");
        String envio = enviar(secretariaA, UUID.randomUUID(), List.of(hermano), 5);
        String viejo = tokenDe("reenvio@mananta.test");
        String detalle = cuerpo(secretariaA.hacer(get(ENVIOS + "/" + envio)));
        String destinatario = JsonPath.read(detalle, "$.destinatarios[0].id");

        MvcResult reenviado = secretariaA.hacerConCsrf(post(ENVIOS + "/" + envio + "/destinatarios/" + destinatario + "/reenviar"));
        assertThat(estado(reenviado)).as(cuerpo(reenviado)).isEqualTo(200);
        assertThat((List<?>) JsonPath.read(cuerpo(reenviado), "$.destinatarios")).hasSize(1);
        assertThat(error(consultar(viejo))).isEqualTo("enlace_no_disponible");
        List<String> tokens = tokensDe("reenvio@mananta.test");
        assertThat(tokens).hasSize(2);
        String nuevo = tokens.stream().filter(t -> !t.equals(viejo)).findFirst().orElseThrow();
        assertThat(estado(consultar(nuevo))).isEqualTo(200);
    }

    @Test
    void revocarUnDestinatarioNoAfectaAOtro() throws Exception {
        String uno = hermano(censoA, "Uno", "uno2@mananta.test");
        String dos = hermano(censoA, "Dos", "dos2@mananta.test");
        String envio = enviar(secretariaA, UUID.randomUUID(), List.of(uno, dos), 5);
        String tokenUno = tokenDe("uno2@mananta.test");
        String tokenDos = tokenDe("dos2@mananta.test");
        String detalle = cuerpo(secretariaA.hacer(get(ENVIOS + "/" + envio)));
        List<String> nombres = JsonPath.read(detalle, "$.destinatarios[*].nombre");
        List<String> ids = JsonPath.read(detalle, "$.destinatarios[*].id");
        String idUno = ids.get(nombres.indexOf(nombres.stream().filter(n -> n.contains("Uno")).findFirst().orElseThrow()));
        assertThat(estado(secretariaA.hacerConCsrf(post(ENVIOS + "/" + envio + "/destinatarios/" + idUno + "/revocar"))))
                .isEqualTo(200);
        assertThat(error(consultar(tokenUno))).isEqualTo("enlace_no_disponible");
        assertThat(estado(consultar(tokenDos))).isEqualTo(200);
    }

    // --- Idempotencia y límites ------------------------------------------------------------------

    @Test
    void repetirElMismoIdNoDuplicaNiElEnvioNiLosCorreos() throws Exception {
        String hermano = hermano(censoA, "Idem", "idem@mananta.test");
        UUID id = UUID.randomUUID();
        enviar(secretariaA, id, List.of(hermano), 5);
        MvcResult otra = secretariaA.hacerConCsrf(json(post(ENVIOS), cuerpoEnvio(id, elementos(), List.of(hermano), 5)));
        assertThat(estado(otra)).as(cuerpo(otra)).isEqualTo(201);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM envio WHERE entidad_id = ?", Long.class, entidadA)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM envio_destinatario WHERE entidad_id = ?", Long.class,
                entidadA)).isEqualTo(1);
        assertThat(tokensDe("idem@mananta.test")).hasSize(1);
    }

    @Test
    void laPeticionTreintaYUnaPorMinutoDeUnaIpYLaDescargaVeintiunaDeUnEnlaceDan429() throws Exception {
        String hermano = hermano(censoA, "Limite", "limite@mananta.test");
        enviar(secretariaA, UUID.randomUUID(), List.of(hermano), 5);
        String token = tokenDe("limite@mananta.test");
        jdbc.update("DELETE FROM limite_ventana");
        for (int i = 1; i <= 20; i++) {
            assertThat(estado(descargar(token, 1))).as("descarga " + i).isEqualTo(200);
        }
        MvcResult excedida = descargar(token, 1);
        assertThat(estado(excedida)).isEqualTo(429);
        assertThat(error(excedida)).isEqualTo("demasiadas_peticiones");

        jdbc.update("DELETE FROM limite_ventana");
        int fallos = 0;
        for (int i = 1; i <= 31; i++) {
            if (estado(consultar("B".repeat(43))) == 429) {
                fallos++;
            }
        }
        assertThat(fallos).isGreaterThanOrEqualTo(1);
        jdbc.update("DELETE FROM limite_ventana");
    }

    // --- Autorización y acceso cruzado -----------------------------------------------------------

    @Test
    void sinPermisoNoSeEnvia() throws Exception {
        String hermano = hermano(censoA, "Permiso", "permiso@mananta.test");
        Navegador lector = personaCon(entidadA, "SECRETARIA:VER", "DOCUMENTOS:VER");
        assertThat(estado(lector.hacer(get(ENVIOS)))).isEqualTo(200);
        assertThat(estado(lector.hacerConCsrf(json(post(ENVIOS), cuerpoEnvio(UUID.randomUUID(), elementos(),
                List.of(hermano), 5))))).isEqualTo(403);
        Navegador sinPermiso = personaCon(entidadA, "CENSO:VER");
        assertThat(estado(sinPermiso.hacer(get(ENVIOS)))).isEqualTo(403);
        // Para enviar un documento hace falta además ver Documentos.
        Navegador sinDocumentos = personaCon(entidadA, "SECRETARIA:EDITAR");
        assertThat(estado(sinDocumentos.hacerConCsrf(json(post(ENVIOS), cuerpoEnvio(UUID.randomUUID(),
                List.of(elemento("DOCUMENTO", documento)), List.of(hermano), 5))))).isEqualTo(403);
    }

    @Test
    void validaciones() throws Exception {
        String hermano = hermano(censoA, "Valida", "valida@mananta.test");
        for (String[] caso : List.of(
                new String[] {cuerpoEnvio(UUID.randomUUID(), List.of(), List.of(hermano), 5), "elementos"},
                new String[] {cuerpoEnvio(UUID.randomUUID(), elementos(), List.of(hermano), 0), "dias"},
                new String[] {cuerpoEnvio(UUID.randomUUID(), elementos(), List.of(hermano), 91), "dias"})) {
            MvcResult r = secretariaA.hacerConCsrf(json(post(ENVIOS), caso[0]));
            assertThat(estado(r)).as(caso[0]).isEqualTo(422);
        }
        // Elemento repetido.
        MvcResult repetido = secretariaA.hacerConCsrf(json(post(ENVIOS), cuerpoEnvio(UUID.randomUUID(),
                List.of(elemento("ACTA", acta), elemento("ACTA", acta)), List.of(hermano), 5)));
        assertThat(estado(repetido)).isEqualTo(422);
    }

    @Test
    void unaEntidadNoVeNiEnviaNiRevocaLoDeOtra() throws Exception {
        String hermano = hermano(censoA, "Cruce", "cruce@mananta.test");
        String envio = enviar(secretariaA, UUID.randomUUID(), List.of(hermano), 5);
        String detalle = cuerpo(secretariaA.hacer(get(ENVIOS + "/" + envio)));
        String destinatario = JsonPath.read(detalle, "$.destinatarios[0].id");

        assertThat(estado(secretariaB.hacer(get(ENVIOS + "/" + envio)))).isEqualTo(404);
        assertThat(cuerpo(secretariaB.hacer(get(ENVIOS)))).doesNotContain(envio);
        assertThat(estado(secretariaB.hacerConCsrf(post(ENVIOS + "/" + envio + "/revocar")))).isEqualTo(404);
        assertThat(estado(secretariaB.hacerConCsrf(post(ENVIOS + "/" + envio + "/destinatarios/" + destinatario
                + "/revocar")))).isEqualTo(404);
        assertThat(estado(secretariaB.hacerConCsrf(post(ENVIOS + "/" + envio + "/destinatarios/" + destinatario
                + "/reenviar")))).isEqualTo(404);
        // B no puede enviar el acta ni el documento de A, ni a hermanos de A.
        String deB = hermanoDeB();
        for (MvcResult r : List.of(
                secretariaB.hacerConCsrf(json(post(ENVIOS), cuerpoEnvio(UUID.randomUUID(),
                        List.of(elemento("ACTA", acta)), List.of(deB), 5))),
                secretariaB.hacerConCsrf(json(post(ENVIOS), cuerpoEnvio(UUID.randomUUID(),
                        List.of(elemento("DOCUMENTO", documento)), List.of(deB), 5))))) {
            assertThat(estado(r)).isEqualTo(404);
        }
        MvcResult aHermanosDeA = secretariaB.hacerConCsrf(json(post(ENVIOS), cuerpoEnvio(UUID.randomUUID(),
                elementosDeB(), List.of(hermano), 5)));
        assertThat(estado(aHermanosDeA)).isEqualTo(422);
        // El enlace sigue siendo de A y funciona (no depende de la sesión de nadie).
        assertThat(estado(consultar(tokenDe("cruce@mananta.test")))).isEqualTo(200);
    }

    // --- Apoyo -----------------------------------------------------------------------------------

    private String enviar(Navegador navegador, UUID id, List<String> hermanos, int dias) throws Exception {
        MvcResult r = navegador.hacerConCsrf(json(post(ENVIOS), cuerpoEnvio(id, elementos(), hermanos, dias)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
    }

    private List<String> elementos() {
        return List.of(elemento("ACTA", acta), elemento("DOCUMENTO", documento));
    }

    private List<String> elementosDeB() throws Exception {
        return List.of();
    }

    private static String elemento(String tipo, String id) {
        return "{\"tipo\": \"" + tipo + "\", \"id\": \"" + id + "\"}";
    }

    private static String cuerpoEnvio(UUID id, List<String> elementos, List<String> hermanos, int dias) {
        return """
                {"id": "%s", "asunto": "Documentación", "mensaje": "Os adjuntamos lo tratado.", "dias": %d,
                 "elementos": [%s], "destinatarios": {"destino": "SELECCION", "hermanos": [%s]}}"""
                .formatted(id, dias, String.join(", ", elementos),
                        String.join(", ", hermanos.stream().map(h -> "\"" + h + "\"").toList()));
    }

    private static String datosActa(String titulo, String cuerpo, int version) {
        return """
                {"titulo": "%s", "cuerpo": "%s", "incluirAsistentes": true, "version": %d}"""
                .formatted(titulo, cuerpo.replace("\"", "\\\""), version);
    }

    private String hermanoDeB() throws Exception {
        Navegador censoB = personaCon(entidadB, "CENSO:EDITAR");
        return hermano(censoB, "DeB", "deb@mananta.test");
    }

    private String documentoNuevo(Navegador navegador, String titulo) throws Exception {
        MvcResult r = navegador.hacerConCsrf(multipart("/api/documentos")
                .file(new MockMultipartFile("datos", "", MediaType.APPLICATION_JSON_VALUE, ("""
                        {"titulo": "%s", "descripcion": "D", "carpetaId": null, "visibilidad": "INTERNO",
                         "perfiles": [], "hermanos": []}""".formatted(titulo)).getBytes(StandardCharsets.UTF_8)))
                .file(new MockMultipartFile("fichero", "documento.pdf", "application/octet-stream",
                        MuestrasFicheros.pdf())));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
    }

    private MvcResult consultar(String token) throws Exception {
        String cuerpo = token == null ? "{}" : "{\"token\": \"" + token + "\"}";
        return new Navegador(mvc, AUTH).hacer(json(post(CONSULTAR), cuerpo));
    }

    private MvcResult descargar(String token, int orden) throws Exception {
        return new Navegador(mvc, AUTH).hacer(json(post(DESCARGAR), "{\"token\": \"" + token + "\", \"elemento\": " + orden + "}"));
    }

    private void assertSinCambios(MvcResult resultado, String cuerpoEsperado) throws Exception {
        assertThat(estado(resultado)).isEqualTo(404);
        // Mismo cuerpo salvo la ruta de la petición (consultar o descargar).
        assertThat(cuerpo(resultado).replaceAll("\"instance\":\"[^\"]*\"", ""))
                .isEqualTo(cuerpoEsperado.replaceAll("\"instance\":\"[^\"]*\"", ""));
    }

    /** Tokens de los correos de envío de esa dirección, del más antiguo al más reciente. */
    private List<String> tokensDe(String direccion) {
        List<String> textos = jdbc.queryForList(
                "SELECT cuerpo_texto FROM correo_saliente WHERE destinatario = ? AND cuerpo_texto LIKE '%/enlace#%' ORDER BY creado",
                String.class, direccion);
        return textos.stream().map(t -> {
            Matcher m = TOKEN.matcher(t);
            return m.find() ? m.group(1) : null;
        }).filter(java.util.Objects::nonNull).toList();
    }

    private String tokenDe(String direccion) {
        List<String> tokens = tokensDe(direccion);
        assertThat(tokens).as("correos de envío a " + direccion).isNotEmpty();
        return tokens.get(tokens.size() - 1);
    }

    private String celebrada(Navegador secretaria, Navegador censo, String acto) throws Exception {
        hermano(censo, "Presente", null);
        hermano(censo, "Ausente", null);
        hermano(censo, "Excusado", null);
        String id = crearConvocatoria(secretaria, acto, LocalDate.now(MADRID).plusDays(10).toString());
        assertThat(estado(secretaria.hacerConCsrf(post(CONVOCATORIAS + "/" + id + "/convocar")))).isEqualTo(200);
        jdbc.update("UPDATE convocatoria SET primera = now() - interval '1 minute', segunda = NULL WHERE id = ?",
                UUID.fromString(id));
        String convocados = cuerpo(secretaria.hacer(get(CONVOCATORIAS + "/" + id + "/convocados")));
        List<String> ids = JsonPath.read(convocados, "$[*].id");
        List<String> nombres = JsonPath.read(convocados, "$[*].nombre");
        StringBuilder cambios = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            String asistencia = nombres.get(i).contains("Presente") ? "PRESENTE"
                    : nombres.get(i).contains("Excusado") ? "EXCUSADO" : "AUSENTE";
            cambios.append(cambios.isEmpty() ? "" : ",").append("{\"convocadoId\": \"").append(ids.get(i))
                    .append("\", \"asistencia\": \"").append(asistencia).append("\"}");
        }
        // Cada llamada crea hermanos nuevos: solo se marcan los de esta convocatoria.
        MvcResult marcar = secretaria.hacerConCsrf(json(put(CONVOCATORIAS + "/" + id + "/asistencia"),
                "{\"cambios\": [" + cambios + "]}"));
        assertThat(estado(marcar)).as(cuerpo(marcar)).isEqualTo(200);
        MvcResult cerrar = secretaria.hacerConCsrf(post(CONVOCATORIAS + "/" + id + "/cerrar-asistencia"));
        assertThat(estado(cerrar)).as(cuerpo(cerrar)).isEqualTo(200);
        return id;
    }

    private String actaBorrador(Navegador secretaria, Navegador censo, String acto) throws Exception {
        String convocatoria = celebrada(secretaria, censo, acto);
        MvcResult creada = secretaria.hacerConCsrf(post(CONVOCATORIAS + "/" + convocatoria + "/acta"));
        assertThat(estado(creada)).as(cuerpo(creada)).isEqualTo(201);
        return JsonPath.read(cuerpo(creada), "$.id");
    }

    private String actaAprobada(Navegador secretaria, Navegador censo, String acto) throws Exception {
        String id = actaBorrador(secretaria, censo, acto);
        String detalle = cuerpo(secretaria.hacer(get(ACTAS + "/" + id)));
        int version = JsonPath.read(detalle, "$.version");
        MvcResult guardada = secretaria.hacerConCsrf(json(put(ACTAS + "/" + id),
                datosActa("Acta aprobada", "<p>Se trataron los puntos del orden del día.</p>", version)));
        assertThat(estado(guardada)).as(cuerpo(guardada)).isEqualTo(200);
        MvcResult aprobada = secretaria.hacerConCsrf(json(post(ACTAS + "/" + id + "/aprobar"), "{\"fecha\": \"" + hoy + "\"}"));
        assertThat(estado(aprobada)).as(cuerpo(aprobada)).isEqualTo(200);
        return id;
    }

    private String crearConvocatoria(Navegador navegador, String acto, String fecha) throws Exception {
        MvcResult resultado = navegador.hacerConCsrf(json(post(CONVOCATORIAS), """
                {"tipoActoId": "%s", "titulo": "Junta de marzo", "fecha": "%s", "horaPrimera": "20:00",
                 "horaSegunda": "20:30", "lugar": "En el cuartel", "puntos": ["Lectura del acta anterior",
                 "Ruegos y preguntas"], "destino": "TODOS"}""".formatted(acto, fecha)));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(201);
        return JsonPath.read(cuerpo(resultado), "$.id");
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
}
