package es.mananta.documentos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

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

/** Biblioteca de documentos: carpetas, versiones, visibilidad en el portal y descarga auditada (S23). */
class DocumentosIT extends PruebaAccesoCruzado {

    private static final String DOCUMENTOS = "/api/documentos";
    private static final String CARPETAS = "/api/documentos/carpetas";
    private static final String PORTAL = "/api/portal/documentos";
    private static final String HERMANOS = "/api/censo/hermanos";

    private Navegador secretariaA;
    private Navegador secretariaB;
    private Navegador censoA;
    private Navegador censoB;

    @BeforeEach
    void preparar() throws Exception {
        AUTH.olvidarFallos();
        secretariaA = personaCon(entidadA, "DOCUMENTOS:EDITAR");
        secretariaB = personaCon(entidadB, "DOCUMENTOS:EDITAR");
        censoA = personaCon(entidadA, "CENSO:EDITAR");
        censoB = personaCon(entidadB, "CENSO:EDITAR");
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void laDescargaCompruebaPermisosYQuedaAuditada() throws Exception {
        UUID junta = perfilNuevo(entidadA, "Junta");
        String elegido = hermano(censoA, "Elegido");
        String otro = hermano(censoA, "Otro");
        Navegador hermanoElegido = hermanoCon(entidadA, elegido);
        Navegador otroHermano = hermanoCon(entidadA, otro);
        Persona vocal = Persona.nueva("Vocal", "hermano");
        UUID usuarioVocal = hermanoConPersona(vocal, entidadA, hermano(censoA, "Vocal"));
        darPerfil(usuarioVocal, entidadA, junta);
        Navegador elVocal = entrar(vocal, entidadA);

        String interno = crear(secretariaA, "Interno", null, "INTERNO", List.of(), List.of());
        String cargos = crear(secretariaA, "Para cargos", null, "SOLO_CARGOS", List.of(), List.of());
        String todos = crear(secretariaA, "Para todos", null, "TODOS", List.of(), List.of());
        String seleccion = crear(secretariaA, "Para el elegido", null, "SELECCION", List.of(), List.of(elegido));

        assertThat(titulos(otroHermano)).containsExactly("Para todos");
        assertThat(titulos(hermanoElegido)).containsExactly("Para el elegido", "Para todos");
        assertThat(titulos(elVocal)).containsExactly("Para cargos", "Para todos");

        // Descargar lo que me corresponde funciona y deja constancia con el origen y la versión.
        long antes = descargasAuditadas(todos);
        MvcResult bajada = otroHermano.hacer(get(PORTAL + "/" + todos + "/descarga"));
        assertThat(estado(bajada)).isEqualTo(200);
        assertThat(bajada.getResponse().getHeader("Content-Disposition")).startsWith("attachment");
        assertThat(descargasAuditadas(todos)).isEqualTo(antes + 1);
        assertThat(jdbc.queryForObject("""
                SELECT detalle ->> 'origen' FROM auditoria WHERE accion = 'documento.descargar' AND recurso_id = ?
                ORDER BY instante DESC LIMIT 1""", String.class, todos)).isEqualTo("PORTAL");

        // Lo que no me corresponde: el mismo 404 que lo inexistente y sin registro de descarga.
        String esperado = null;
        for (String id : List.of(interno, cargos, seleccion, UUID.randomUUID().toString())) {
            MvcResult resultado = otroHermano.hacer(get(PORTAL + "/" + id + "/descarga"));
            assertThat(estado(resultado)).as(id).isEqualTo(404);
            String cuerpo = cuerpo(resultado).replaceAll("\"instance\":\"[^\"]*\"", "");
            if (esperado == null) {
                esperado = cuerpo;
            }
            assertThat(cuerpo).as(id).isEqualTo(esperado);
            assertThat(descargasAuditadas(id)).as(id).isZero();
        }
        assertThat(estado(elVocal.hacer(get(PORTAL + "/" + cargos + "/descarga")))).isEqualTo(200);
        assertThat(estado(hermanoElegido.hacer(get(PORTAL + "/" + seleccion + "/descarga")))).isEqualTo(200);

        // Gestión descarga cualquier versión, también auditada.
        String version = JsonPath.read(cuerpo(secretariaA.hacer(get(DOCUMENTOS + "/" + interno))), "$.versiones[0].id");
        assertThat(estado(secretariaA.hacer(get(DOCUMENTOS + "/" + interno + "/versiones/" + version + "/descarga"))))
                .isEqualTo(200);
        assertThat(jdbc.queryForObject("""
                SELECT detalle ->> 'origen' FROM auditoria WHERE accion = 'documento.descargar' AND recurso_id = ?""",
                String.class, interno)).isEqualTo("GESTION");

        // El cargo se mira al consultar: dárselo hace que lo vea; quitárselo, que deje de verlo.
        UUID usuarioOtro = jdbc.queryForObject("SELECT usuario_id FROM membresia WHERE hermano_id = ?", UUID.class,
                UUID.fromString(otro));
        darPerfil(usuarioOtro, entidadA, junta);
        assertThat(titulos(otroHermano)).contains("Para cargos");
        jdbc.update("DELETE FROM membresia_perfil WHERE perfil_id = ? AND membresia_id IN "
                + "(SELECT id FROM membresia WHERE usuario_id = ?)", junta, usuarioOtro);
        assertThat(titulos(otroHermano)).doesNotContain("Para cargos");

        // Un parámetro del navegador no cambia nada.
        assertThat(estado(otroHermano.hacer(get(PORTAL + "/" + seleccion + "/descarga").param("hermanoId", elegido))))
                .isEqualTo(404);
    }

    @Test
    void elPortalSoloDaLaVersionVigente() throws Exception {
        Navegador hermano = hermanoCon(entidadA, hermano(censoA, "Lector"));
        String documento = crear(secretariaA, "Estatutos", null, "TODOS", List.of(), List.of());
        MvcResult segunda = subirVersion(secretariaA, documento, "estatutos-2.png", MuestrasFicheros.png(), "Reforma");
        assertThat(estado(segunda)).as(cuerpo(segunda)).isEqualTo(200);
        assertThat((List<Integer>) JsonPath.read(cuerpo(segunda), "$.versiones[*].numero")).containsExactly(2, 1);
        assertThat((Boolean) JsonPath.read(cuerpo(segunda), "$.versiones[0].vigente")).isTrue();
        assertThat((String) JsonPath.read(cuerpo(segunda), "$.versiones[0].nota")).isEqualTo("Reforma");

        MvcResult bajada = hermano.hacer(get(PORTAL + "/" + documento + "/descarga"));
        assertThat(estado(bajada)).isEqualTo(200);
        assertThat(bajada.getResponse().getContentAsByteArray()).isEqualTo(MuestrasFicheros.png());
        List<Object> lista = JsonPath.read(cuerpo(hermano.hacer(get(PORTAL))), "$.elementos[?(@.titulo == 'Estatutos')].version");
        assertThat(lista).containsExactly(2);
    }

    // --- Acceso cruzado --------------------------------------------------------------------------

    @Test
    void losDocumentosDeUnaEntidadNoSeVenNiSeTocanDesdeOtra() throws Exception {
        String hermanoA = hermano(censoA, "DeA");
        String hermanoB = hermano(censoB, "DeB");
        UUID perfilA = perfilNuevo(entidadA, "Cargo A");
        String carpetaA = carpeta(secretariaA, "Actas", null);
        String documento = crear(secretariaA, "Solo de A", carpetaA, "TODOS", List.of(), List.of());
        MvcResult conDos = subirVersion(secretariaA, documento, "v2.pdf", MuestrasFicheros.pdf(), null);
        String antigua = JsonPath.read(cuerpo(conDos), "$.versiones[1].id");
        Navegador enB = hermanoCon(entidadB, hermanoB);

        assertThat(titulos(enB)).doesNotContain("Solo de A");
        assertThat(estado(enB.hacer(get(PORTAL + "/" + documento + "/descarga")))).isEqualTo(404);
        assertThat((List<?>) JsonPath.read(cuerpo(enB.hacer(get(PORTAL + "/carpetas"))), "$")).isEmpty();
        assertThat((List<?>) JsonPath.read(cuerpo(enB.hacer(get(PORTAL).param("carpeta", carpetaA))), "$.elementos"))
                .isEmpty();

        String datos = cuerpoDocumento("Cambiado", null, "TODOS", List.of(), List.of());
        for (MvcResult resultado : List.of(
                secretariaB.hacer(get(DOCUMENTOS + "/" + documento)),
                secretariaB.hacer(get(DOCUMENTOS + "/" + documento + "/versiones/" + antigua + "/descarga")),
                secretariaB.hacerConCsrf(json(put(DOCUMENTOS + "/" + documento), datos)),
                subirVersion(secretariaB, documento, "x.pdf", MuestrasFicheros.pdf(), null),
                secretariaB.hacerConCsrf(delete(DOCUMENTOS + "/" + documento + "/versiones/" + antigua)),
                secretariaB.hacerConCsrf(delete(DOCUMENTOS + "/" + documento)),
                secretariaB.hacerConCsrf(json(put(CARPETAS + "/" + carpetaA), "{\"nombre\": \"Mía\"}")),
                secretariaB.hacerConCsrf(delete(CARPETAS + "/" + carpetaA)))) {
            assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(404);
        }
        assertThat((List<String>) JsonPath.read(cuerpo(secretariaB.hacer(get(CARPETAS))), "$[*].id"))
                .doesNotContain(carpetaA);
        assertThat((List<String>) JsonPath.read(cuerpo(secretariaB.hacer(get(DOCUMENTOS).param("buscar", "Solo"))),
                "$.elementos[*].id")).doesNotContain(documento);
        assertThat((String) JsonPath.read(cuerpo(secretariaA.hacer(get(DOCUMENTOS + "/" + documento))), "$.titulo"))
                .isEqualTo("Solo de A");

        // B no usa una carpeta, un perfil o un hermano de A.
        MvcResult enCarpeta = crearCon(secretariaB, cuerpoDocumento("X", carpetaA, "TODOS", List.of(), List.of()));
        assertThat(estado(enCarpeta)).isEqualTo(422);
        assertThat(campo(enCarpeta)).isEqualTo("carpetaId");
        MvcResult bajoCarpeta = secretariaB.hacerConCsrf(json(post(CARPETAS),
                "{\"nombre\": \"Dentro\", \"padreId\": \"" + carpetaA + "\"}"));
        assertThat(estado(bajoCarpeta)).isEqualTo(422);
        MvcResult conPerfil = crearCon(secretariaB,
                cuerpoDocumento("X", null, "SELECCION", List.of(perfilA.toString()), List.of()));
        assertThat(estado(conPerfil)).isEqualTo(422);
        assertThat(campo(conPerfil)).isEqualTo("perfiles");
        MvcResult alcanceAjeno = secretariaB.hacerConCsrf(json(post(DOCUMENTOS + "/alcance"),
                "{\"visibilidad\": \"SELECCION\", \"hermanos\": [\"" + hermanoA + "\"]}"));
        assertThat(estado(alcanceAjeno)).isEqualTo(422);
        MvcResult conHermano = crearCon(secretariaB, cuerpoDocumento("X", null, "SELECCION", List.of(), List.of(hermanoA)));
        assertThat(estado(conHermano)).isEqualTo(422);
        assertThat(campo(conHermano)).isEqualTo("hermanos");
    }

    @Test
    void conVariasEntidadesElPortalMuestraSoloLosDeLaActiva() throws Exception {
        crear(secretariaA, "Documento de A", null, "TODOS", List.of(), List.of());
        String deB = crear(secretariaB, "Documento de B", null, "TODOS", List.of(), List.of());
        Persona persona = Persona.nueva("En dos entidades", "hermano");
        datos.usuarioEn(persona, entidadA, entidadB);
        Navegador navegador = new Navegador(mvc, AUTH);
        navegador.entrar(persona);

        cambiarEntidad(navegador, entidadA);
        assertThat(titulos(navegador)).contains("Documento de A").doesNotContain("Documento de B");
        assertThat(estado(navegador.hacer(get(PORTAL + "/" + deB + "/descarga")))).isEqualTo(404);
        cambiarEntidad(navegador, entidadB);
        assertThat(titulos(navegador)).contains("Documento de B").doesNotContain("Documento de A");
    }

    // --- Carpetas --------------------------------------------------------------------------------

    @Test
    void lasCarpetasTienenTresNivelesSinCiclosYSoloSeBorranVacias() throws Exception {
        String uno = carpeta(secretariaA, "Uno", null);
        String dos = carpeta(secretariaA, "Dos", uno);
        String tres = carpeta(secretariaA, "Tres", dos);
        MvcResult cuarto = secretariaA.hacerConCsrf(json(post(CARPETAS),
                "{\"nombre\": \"Cuatro\", \"padreId\": \"" + tres + "\"}"));
        assertThat(estado(cuarto)).isEqualTo(422);
        assertThat(campo(cuarto)).isEqualTo("padreId");

        // Nombre repetido entre hermanas (sin distinguir mayúsculas); en otra carpeta sí vale.
        MvcResult repetida = secretariaA.hacerConCsrf(json(post(CARPETAS),
                "{\"nombre\": \"dos\", \"padreId\": \"" + uno + "\"}"));
        assertThat(estado(repetida)).isEqualTo(409);
        assertThat(error(repetida)).isEqualTo("nombre_repetido");
        carpeta(secretariaA, "Dos", null);

        // Mover dentro de sí misma o de una hija: 422. Mover un árbol de 2 niveles bajo uno de 2: 422.
        assertThat(estado(mover(uno, "Uno", tres))).isEqualTo(422);
        assertThat(estado(mover(uno, "Uno", uno))).isEqualTo(422);
        String otra = carpeta(secretariaA, "Otra", null);
        String otraHija = carpeta(secretariaA, "Otra hija", otra);
        assertThat(estado(mover(dos, "Dos", otraHija))).isEqualTo(422);
        // Mover a la raíz baja el nivel de todo lo que contiene.
        MvcResult aRaiz = mover(dos, "Dos bis", null);
        assertThat(estado(aRaiz)).as(cuerpo(aRaiz)).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT nivel FROM documento_carpeta WHERE id = ?", Integer.class,
                UUID.fromString(tres))).isEqualTo(2);

        // Solo se borra vacía.
        crear(secretariaA, "Dentro", tres, "INTERNO", List.of(), List.of());
        MvcResult conDocumento = secretariaA.hacerConCsrf(delete(CARPETAS + "/" + tres));
        assertThat(estado(conDocumento)).isEqualTo(409);
        assertThat(error(conDocumento)).isEqualTo("carpeta_no_vacia");
        assertThat(error(secretariaA.hacerConCsrf(delete(CARPETAS + "/" + otra)))).isEqualTo("carpeta_no_vacia");
        assertThat(estado(secretariaA.hacerConCsrf(delete(CARPETAS + "/" + otraHija)))).isEqualTo(204);

        List<Integer> documentos = JsonPath.read(cuerpo(secretariaA.hacer(get(CARPETAS))),
                "$[?(@.id == '" + tres + "')].documentos");
        assertThat(documentos).containsExactly(1);
    }

    @Test
    void elPortalEnseñaLasCarpetasConAlgoVisibleYLosRecientes() throws Exception {
        Navegador hermano = hermanoCon(entidadA, hermano(censoA, "Curioso"));
        String raiz = carpeta(secretariaA, "Publica", null);
        String hija = carpeta(secretariaA, "Hija", raiz);
        String vacia = carpeta(secretariaA, "Solo internos", null);
        crear(secretariaA, "Visible", hija, "TODOS", List.of(), List.of());
        crear(secretariaA, "Oculto", vacia, "INTERNO", List.of(), List.of());

        assertThat((List<String>) JsonPath.read(cuerpo(hermano.hacer(get(PORTAL + "/carpetas"))), "$[*].id"))
                .containsExactlyInAnyOrder(raiz, hija);
        assertThat((List<String>) JsonPath.read(cuerpo(hermano.hacer(get(PORTAL).param("carpeta", hija))),
                "$.elementos[*].titulo")).containsExactly("Visible");
        assertThat((List<String>) JsonPath.read(cuerpo(hermano.hacer(get(PORTAL).param("buscar", "visi"))),
                "$.elementos[*].titulo")).containsExactly("Visible");
        assertThat((List<String>) JsonPath.read(cuerpo(hermano.hacer(get(PORTAL).param("buscar", "oculto"))),
                "$.elementos[*].titulo")).isEmpty();
        assertThat((List<String>) JsonPath.read(cuerpo(hermano.hacer(get(PORTAL + "/recientes"))), "$[*].titulo"))
                .contains("Visible").doesNotContain("Oculto");
    }

    // --- Publicar, versiones y ficheros ----------------------------------------------------------

    @Test
    void publicarYRetirarCambianLaVisibilidadYQuedanAuditados() throws Exception {
        Navegador hermano = hermanoCon(entidadA, hermano(censoA, "Atento"));
        String documento = crear(secretariaA, "Memoria", null, "INTERNO", List.of(), List.of());
        assertThat(titulos(hermano)).doesNotContain("Memoria");
        assertThat(personas(secretariaA, "INTERNO")).isZero();

        MvcResult publicado = secretariaA.hacerConCsrf(json(put(DOCUMENTOS + "/" + documento),
                cuerpoDocumento("Memoria", null, "TODOS", List.of(), List.of())));
        assertThat(estado(publicado)).as(cuerpo(publicado)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(publicado), "$.publicadoEn")).isNotNull();
        assertThat(titulos(hermano)).contains("Memoria");
        assertThat(personas(secretariaA, "TODOS")).isPositive();

        secretariaA.hacerConCsrf(json(put(DOCUMENTOS + "/" + documento),
                cuerpoDocumento("Memoria", null, "INTERNO", List.of(), List.of())));
        assertThat(titulos(hermano)).doesNotContain("Memoria");
        assertThat(jdbc.queryForList("SELECT accion FROM auditoria WHERE recurso_id = ? AND accion LIKE 'documento.%' "
                + "ORDER BY instante", String.class, documento))
                .contains("documento.crear", "documento.publicar", "documento.retirar");

        MvcResult vacia = crearCon(secretariaA, cuerpoDocumento("X", null, "SELECCION", List.of(), List.of()));
        assertThat(estado(vacia)).isEqualTo(422);
        assertThat(campo(vacia)).isEqualTo("visibilidad");
    }

    @Test
    void comoMuchoVeinteVersionesYNoSeBorraLaVigente() throws Exception {
        String documento = crear(secretariaA, "Reglamento", null, "INTERNO", List.of(), List.of());
        MvcResult ultima = null;
        for (int i = 2; i <= 20; i++) {
            ultima = subirVersion(secretariaA, documento, "v" + i + ".pdf", MuestrasFicheros.pdf(), null);
            assertThat(estado(ultima)).as(cuerpo(ultima)).isEqualTo(200);
        }
        MvcResult veintiuna = subirVersion(secretariaA, documento, "v21.pdf", MuestrasFicheros.pdf(), null);
        assertThat(estado(veintiuna)).isEqualTo(409);
        assertThat(error(veintiuna)).isEqualTo("max_versiones");

        String vigente = JsonPath.read(cuerpo(ultima), "$.versiones[0].id");
        String primera = JsonPath.read(cuerpo(ultima), "$.versiones[19].id");
        MvcResult borrarVigente = secretariaA.hacerConCsrf(delete(DOCUMENTOS + "/" + documento + "/versiones/" + vigente));
        assertThat(estado(borrarVigente)).isEqualTo(409);
        assertThat(error(borrarVigente)).isEqualTo("version_vigente");
        UUID ficheroPrimera = jdbc.queryForObject("SELECT fichero_id FROM documento_version WHERE id = ?", UUID.class,
                UUID.fromString(primera));
        assertThat(estado(secretariaA.hacerConCsrf(delete(DOCUMENTOS + "/" + documento + "/versiones/" + primera))))
                .isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fichero WHERE id = ?", Long.class, ficheroPrimera)).isZero();
        assertThat(estado(subirVersion(secretariaA, documento, "otra.pdf", MuestrasFicheros.pdf(), null))).isEqualTo(200);

        // Borrar el documento se lleva todas sus versiones y ficheros.
        assertThat(estado(secretariaA.hacerConCsrf(delete(DOCUMENTOS + "/" + documento)))).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM documento_version WHERE documento_id = ?", Long.class,
                UUID.fromString(documento))).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fichero WHERE modulo = 'documentos' AND entidad_id = ? "
                + "AND id NOT IN (SELECT fichero_id FROM documento_version)", Long.class, entidadA)).isZero();
        assertThat(estado(secretariaA.hacer(get(DOCUMENTOS + "/" + documento)))).isEqualTo(404);
    }

    @Test
    void soloSeAdmitenFicherosPermitidosYUnaVersionDebeSerDeSuDocumento() throws Exception {
        MvcResult ejecutable = crearCon(secretariaA, cuerpoDocumento("Malo", null, "INTERNO", List.of(), List.of()),
                "factura.pdf", MuestrasFicheros.ejecutable());
        assertThat(estado(ejecutable)).isEqualTo(422);
        assertThat(error(ejecutable)).isEqualTo("tipo_fichero_no_permitido");
        MvcResult svg = crearCon(secretariaA, cuerpoDocumento("Malo", null, "INTERNO", List.of(), List.of()),
                "logo.svg", MuestrasFicheros.svgConScript());
        assertThat(estado(svg)).isEqualTo(422);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM documento WHERE titulo = 'Malo'", Long.class)).isZero();
        MvcResult sinFichero = secretariaA.hacerConCsrf(multipart(DOCUMENTOS).file(new MockMultipartFile("datos", "",
                MediaType.APPLICATION_JSON_VALUE, cuerpoDocumento("Sin", null, "INTERNO", List.of(), List.of())
                        .getBytes(StandardCharsets.UTF_8))));
        assertThat(estado(sinFichero)).isEqualTo(400);
        assertThat(error(sinFichero)).isEqualTo("peticion_invalida");

        MvcResult larga = subirVersion(secretariaA, crear(secretariaA, "Nota", null, "INTERNO", List.of(), List.of()),
                "n.pdf", MuestrasFicheros.pdf(), "x".repeat(201));
        assertThat(estado(larga)).isEqualTo(422);

        String uno = crear(secretariaA, "Uno", null, "INTERNO", List.of(), List.of());
        String dos = crear(secretariaA, "Dos", null, "INTERNO", List.of(), List.of());
        String versionDeDos = JsonPath.read(cuerpo(secretariaA.hacer(get(DOCUMENTOS + "/" + dos))), "$.versiones[0].id");
        assertThat(estado(secretariaA.hacer(get(DOCUMENTOS + "/" + uno + "/versiones/" + versionDeDos + "/descarga"))))
                .isEqualTo(404);
    }

    @Test
    void lasDescargasTienenUnLimitePorMinuto() throws Exception {
        String documento = crear(secretariaA, "Muy pedido", null, "INTERNO", List.of(), List.of());
        String version = JsonPath.read(cuerpo(secretariaA.hacer(get(DOCUMENTOS + "/" + documento))), "$.versiones[0].id");
        String ruta = DOCUMENTOS + "/" + documento + "/versiones/" + version + "/descarga";
        for (int i = 0; i < DocumentosService.DESCARGAS_POR_MINUTO; i++) {
            assertThat(estado(secretariaA.hacer(get(ruta)))).as("descarga " + i).isEqualTo(200);
        }
        MvcResult exceso = secretariaA.hacer(get(ruta));
        assertThat(estado(exceso)).isEqualTo(429);
        assertThat(error(exceso)).isEqualTo("demasiadas_peticiones");
    }

    // --- Autorización ----------------------------------------------------------------------------

    @Test
    void conVerSeConsultaPeroNoSeEscribeYSinPermisoNiSeConsulta() throws Exception {
        String documento = crear(secretariaA, "Consultable", null, "INTERNO", List.of(), List.of());
        Navegador lector = personaCon(entidadA, "DOCUMENTOS:VER");
        assertThat(estado(lector.hacer(get(DOCUMENTOS)))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(DOCUMENTOS + "/" + documento)))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(CARPETAS)))).isEqualTo(200);
        assertThat(estado(crearCon(lector, cuerpoDocumento("No", null, "INTERNO", List.of(), List.of())))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(post(CARPETAS), "{\"nombre\": \"No\"}")))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(delete(DOCUMENTOS + "/" + documento)))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(post(DOCUMENTOS + "/alcance"), "{\"visibilidad\": \"TODOS\"}"))))
                .isEqualTo(403);

        // Sin permiso de documentos: no entra en Gestión, pero su portal sí funciona.
        assertThat(estado(censoA.hacer(get(DOCUMENTOS)))).isEqualTo(403);
        assertThat(estado(censoA.hacer(get(PORTAL)))).isEqualTo(200);
    }

    @Test
    void conLaEntidadEnSoloLecturaNoSeSube() throws Exception {
        String documento = crear(secretariaA, "Bloqueado", null, "INTERNO", List.of(), List.of());
        datos.estadoEntidad(entidadA, "SOLO_LECTURA");
        try {
            MvcResult resultado = subirVersion(secretariaA, documento, "v2.pdf", MuestrasFicheros.pdf(), null);
            assertThat(estado(resultado)).isEqualTo(409);
            assertThat(error(resultado)).isEqualTo("entidad_solo_lectura");
            assertThat(estado(secretariaA.hacer(get(DOCUMENTOS + "/" + documento)))).isEqualTo(200);
        } finally {
            datos.estadoEntidad(entidadA, "ACTIVA");
        }
    }

    // --- Utilidades ------------------------------------------------------------------------------

    private MvcResult mover(String carpeta, String nombre, String padre) throws Exception {
        String padreJson = padre == null ? "null" : "\"" + padre + "\"";
        return secretariaA.hacerConCsrf(json(put(CARPETAS + "/" + carpeta),
                "{\"nombre\": \"" + nombre + "\", \"padreId\": " + padreJson + "}"));
    }

    private String carpeta(Navegador navegador, String nombre, String padre) throws Exception {
        String padreJson = padre == null ? "null" : "\"" + padre + "\"";
        MvcResult resultado = navegador.hacerConCsrf(json(post(CARPETAS),
                "{\"nombre\": \"" + nombre + "\", \"padreId\": " + padreJson + "}"));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(201);
        return JsonPath.read(cuerpo(resultado), "$.id");
    }

    private String crear(Navegador navegador, String titulo, String carpeta, String visibilidad, List<String> perfiles,
            List<String> hermanos) throws Exception {
        MvcResult resultado = crearCon(navegador, cuerpoDocumento(titulo, carpeta, visibilidad, perfiles, hermanos));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(201);
        return JsonPath.read(cuerpo(resultado), "$.id");
    }

    private static MvcResult crearCon(Navegador navegador, String datos) throws Exception {
        return crearCon(navegador, datos, "documento.pdf", MuestrasFicheros.pdf());
    }

    private static MvcResult crearCon(Navegador navegador, String datos, String nombre, byte[] contenido)
            throws Exception {
        return navegador.hacerConCsrf(multipart(DOCUMENTOS)
                .file(new MockMultipartFile("datos", "", MediaType.APPLICATION_JSON_VALUE,
                        datos.getBytes(StandardCharsets.UTF_8)))
                .file(new MockMultipartFile("fichero", nombre, "application/octet-stream", contenido)));
    }

    private static MvcResult subirVersion(Navegador navegador, String documento, String nombre, byte[] contenido,
            String nota) throws Exception {
        var peticion = multipart(DOCUMENTOS + "/" + documento + "/versiones")
                .file(new MockMultipartFile("fichero", nombre, "application/octet-stream", contenido));
        if (nota != null) {
            peticion.param("nota", nota);
        }
        return navegador.hacerConCsrf(peticion);
    }

    private static String cuerpoDocumento(String titulo, String carpeta, String visibilidad, List<String> perfiles,
            List<String> hermanos) {
        String carpetaJson = carpeta == null ? "null" : "\"" + carpeta + "\"";
        return """
                {"titulo": "%s", "descripcion": "Descripción de %s", "carpetaId": %s, "visibilidad": "%s",
                 "perfiles": [%s], "hermanos": [%s]}""".formatted(titulo, titulo, carpetaJson, visibilidad,
                comillas(perfiles), comillas(hermanos));
    }

    private static String comillas(List<String> ids) {
        return String.join(", ", ids.stream().map(id -> "\"" + id + "\"").toList());
    }

    private static int personas(Navegador navegador, String visibilidad) throws Exception {
        MvcResult resultado = navegador.hacerConCsrf(json(post(DOCUMENTOS + "/alcance"),
                "{\"visibilidad\": \"" + visibilidad + "\"}"));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(200);
        return JsonPath.read(cuerpo(resultado), "$.personas");
    }

    private long descargasAuditadas(String documento) {
        return jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE accion = 'documento.descargar' "
                + "AND resultado = 'EXITO' AND recurso_id = ?", Long.class, documento);
    }

    /** Títulos de los documentos de la raíz que ve la persona en su portal, por orden alfabético. */
    private static List<String> titulos(Navegador navegador) throws Exception {
        MvcResult resultado = navegador.hacer(get(PORTAL));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(200);
        return JsonPath.read(cuerpo(resultado), "$.elementos[*].titulo");
    }

    private String hermano(Navegador navegador, String nombre) throws Exception {
        MvcResult resultado = navegador.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba"}""".formatted(nombre)));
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
