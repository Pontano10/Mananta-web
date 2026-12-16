package es.mananta.secretaria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Actas: inmutables una vez aprobadas (API y SQL), numeración, PDF, libro y acceso cruzado (S25). */
class ActasIT extends PruebaAccesoCruzado {

    private static final String CONVOCATORIAS = "/api/secretaria/convocatorias";
    private static final String ACTAS = "/api/secretaria/actas";
    private static final String HERMANOS = "/api/censo/hermanos";
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private Navegador secretariaA;
    private Navegador secretariaB;
    private Navegador censoA;
    private Navegador censoB;
    private String juntaA;
    private String juntaB;
    private String hoy;
    private int anio;

    @BeforeEach
    void preparar() throws Exception {
        AUTH.olvidarFallos();
        secretariaA = personaCon(entidadA, "SECRETARIA:EDITAR", "CONFIGURACION:EDITAR");
        secretariaB = personaCon(entidadB, "SECRETARIA:EDITAR");
        censoA = personaCon(entidadA, "CENSO:EDITAR");
        censoB = personaCon(entidadB, "CENSO:EDITAR");
        juntaA = actoNuevo(entidadA, "Junta ordinaria");
        juntaB = actoNuevo(entidadB, "Junta ordinaria");
        hoy = LocalDate.now(MADRID).toString();
        anio = LocalDate.now(MADRID).getYear();
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void unActaAprobadaNoSeModificaNiSeBorraPorLaApi() throws Exception {
        String convocatoria = celebrada(secretariaA, censoA, juntaA);
        MvcResult creada = secretariaA.hacerConCsrf(post(CONVOCATORIAS + "/" + convocatoria + "/acta"));
        assertThat(estado(creada)).as(cuerpo(creada)).isEqualTo(201);
        String id = JsonPath.read(cuerpo(creada), "$.id");
        assertThat((String) JsonPath.read(cuerpo(creada), "$.cuerpo")).contains("<h3>1. Lectura del acta anterior</h3>",
                "<h3>2. Ruegos y preguntas</h3>");
        assertThat((String) JsonPath.read(cuerpo(creada), "$.titulo")).isEqualTo("Acta de Junta de marzo");
        assertThat((Integer) JsonPath.read(cuerpo(creada), "$.reunion.presentes")).isEqualTo(1);
        assertThat((List<String>) JsonPath.read(cuerpo(creada), "$.reunion.asistentes")).hasSize(1);
        // La convocatoria enlaza con su acta.
        assertThat((String) JsonPath.read(cuerpo(secretariaA.hacer(get(CONVOCATORIAS + "/" + convocatoria))), "$.actaId"))
                .isEqualTo(id);

        int version = guardar(id, "Acta de la junta", "<p>Se aprueba el acta anterior por <strong>unanimidad</strong>.</p>");
        MvcResult aprobada = aprobar(id, hoy, "Junta ordinaria de enero");
        assertThat(estado(aprobada)).as(cuerpo(aprobada)).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(aprobada), "$.numero")).isEqualTo(1);
        assertThat((String) JsonPath.read(cuerpo(aprobada), "$.estado")).isEqualTo("APROBADA");
        String huella = JsonPath.read(cuerpo(aprobada), "$.pdfHuella");

        // Nada vuelve a cambiarla.
        MvcResult editar = secretariaA.hacerConCsrf(json(put(ACTAS + "/" + id), datosActa("Otro", "<p>Otro</p>", version + 1)));
        assertThat(estado(editar)).isEqualTo(409);
        assertThat(error(editar)).isEqualTo("acta_aprobada");
        assertThat(error(secretariaA.hacerConCsrf(delete(ACTAS + "/" + id)))).isEqualTo("acta_aprobada");
        assertThat(error(aprobar(id, hoy, null))).isEqualTo("acta_aprobada");
        assertThat(error(secretariaA.hacerConCsrf(post(CONVOCATORIAS + "/" + convocatoria + "/acta"))))
                .isEqualTo("ya_tiene_acta");
        assertThat(error(secretariaA.hacerConCsrf(post(CONVOCATORIAS + "/" + convocatoria + "/reabrir-asistencia"))))
                .isEqualTo("con_acta");
        String detalle = cuerpo(secretariaA.hacer(get(ACTAS + "/" + id)));
        assertThat((String) JsonPath.read(detalle, "$.titulo")).isEqualTo("Acta de la junta");
        assertThat((String) JsonPath.read(detalle, "$.pdfHuella")).isEqualTo(huella);

        // El PDF definitivo es el guardado: misma huella, con número, entidad, datos, orden del día, texto y firmas.
        MvcResult pdf = secretariaA.hacer(get(ACTAS + "/" + id + "/pdf"));
        assertThat(estado(pdf)).isEqualTo(200);
        assertThat(pdf.getResponse().getContentType()).isEqualTo("application/pdf");
        byte[] contenido = pdf.getResponse().getContentAsByteArray();
        assertThat(sha256(contenido)).isEqualTo(huella);
        String texto = texto(contenido);
        assertThat(texto).contains("Acta n.º 1/" + anio, "Corporación A de prueba", "Junta ordinaria",
                "Lectura del acta anterior", "Ruegos y preguntas", "unanimidad", "En el cuartel",
                "V.º B.º El/La Presidente/a", "El/La Secretario/a", "Junta ordinaria de enero")
                .doesNotContain("BORRADOR");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE accion = 'acta.aprobar' AND entidad_id = ?",
                Long.class, entidadA)).isEqualTo(1);
    }

    @Test
    void unActaAprobadaNoSeModificaNiSeBorraPorSql() throws Exception {
        String id = actaAprobada(secretariaA, censoA, juntaA);
        UUID acta = UUID.fromString(id);
        assertThatThrownBy(() -> jdbc.update("UPDATE acta SET cuerpo = '<p>cambiado</p>' WHERE id = ?", acta))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("no se puede modificar");
        assertThatThrownBy(() -> jdbc.update("UPDATE acta SET estado = 'BORRADOR', numero = NULL WHERE id = ?", acta))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM acta WHERE id = ?", acta))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("no se puede borrar");

        // Una diligencia se añade (y regenera el PDF), pero tampoco se toca después.
        String antes = JsonPath.read(cuerpo(secretariaA.hacer(get(ACTAS + "/" + id))), "$.pdfHuella");
        MvcResult diligencia = secretariaA.hacerConCsrf(json(post(ACTAS + "/" + id + "/diligencias"),
                "{\"texto\": \"Se corrige el nombre del tesorero.\"}"));
        assertThat(estado(diligencia)).as(cuerpo(diligencia)).isEqualTo(200);
        assertThat((List<String>) JsonPath.read(cuerpo(diligencia), "$.diligencias[*].texto"))
                .containsExactly("Se corrige el nombre del tesorero.");
        String despues = JsonPath.read(cuerpo(diligencia), "$.pdfHuella");
        assertThat(despues).isNotEqualTo(antes);
        byte[] pdf = secretariaA.hacer(get(ACTAS + "/" + id + "/pdf")).getResponse().getContentAsByteArray();
        assertThat(sha256(pdf)).isEqualTo(despues);
        assertThat(texto(pdf)).contains("Diligencias", "Se corrige el nombre del tesorero.");
        assertThatThrownBy(() -> jdbc.update("UPDATE acta_diligencia SET texto = 'otro' WHERE acta_id = ?", acta))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM acta_diligencia WHERE acta_id = ?", acta))
                .isInstanceOf(DataAccessException.class);

        // A un borrador no se le añaden diligencias, ni por la API ni por SQL.
        String borrador = actaBorrador(secretariaA, censoA, juntaA);
        assertThat(estado(secretariaA.hacerConCsrf(json(post(ACTAS + "/" + borrador + "/diligencias"),
                "{\"texto\": \"No\"}")))).isEqualTo(409);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO acta_diligencia (id, entidad_id, acta_id, texto, creado_por)
                SELECT ?, entidad_id, id, 'x', creado_por FROM acta WHERE id = ?""", UUID.randomUUID(),
                UUID.fromString(borrador))).isInstanceOf(DataAccessException.class);
        // Un borrador sí se borra.
        assertThat(estado(secretariaA.hacerConCsrf(delete(ACTAS + "/" + borrador)))).isEqualTo(204);
        assertThat(estado(secretariaA.hacer(get(ACTAS + "/" + borrador)))).isEqualTo(404);
    }

    // --- Numeración y libro ----------------------------------------------------------------------

    @Test
    void laNumeracionEsCorrelativaPorAnioTambienAprobandoALaVez() throws Exception {
        String uno = actaBorrador(secretariaA, censoA, juntaA);
        String dos = actaBorrador(secretariaA, censoA, juntaA);
        guardar(uno, "Primera", "<p>Texto uno</p>");
        guardar(dos, "Segunda", "<p>Texto dos</p>");

        ExecutorService hilos = Executors.newFixedThreadPool(2);
        List<Integer> numeros = Collections.synchronizedList(new ArrayList<>());
        try {
            List<Callable<Integer>> tareas = new ArrayList<>();
            for (String id : List.of(uno, dos)) {
                tareas.add(() -> {
                    MvcResult r = aprobar(id, hoy, null);
                    assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
                    numeros.add(JsonPath.read(cuerpo(r), "$.numero"));
                    return 0;
                });
            }
            for (Future<Integer> f : hilos.invokeAll(tareas)) {
                f.get();
            }
        } finally {
            hilos.shutdown();
        }
        assertThat(numeros).containsExactlyInAnyOrder(1, 2);

        // Otro año empieza en 1; la otra entidad lleva su propia cuenta.
        String convocatoria = celebrada(secretariaA, censoA, juntaA);
        jdbc.update("UPDATE convocatoria SET primera = primera - interval '1 year', segunda = NULL WHERE id = ?",
                UUID.fromString(convocatoria));
        String anterior = JsonPath.read(cuerpo(secretariaA.hacerConCsrf(post(CONVOCATORIAS + "/" + convocatoria + "/acta"))),
                "$.id");
        guardar(anterior, "Del año pasado", "<p>Texto</p>");
        MvcResult pasada = aprobar(anterior, hoy, null);
        assertThat((Integer) JsonPath.read(cuerpo(pasada), "$.numero")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(cuerpo(pasada), "$.anio")).isEqualTo(anio - 1);
        String deB = actaAprobada(secretariaB, censoB, juntaB);
        assertThat((Integer) JsonPath.read(cuerpo(secretariaB.hacer(get(ACTAS + "/" + deB))), "$.numero")).isEqualTo(1);

        // El libro del año: portada con índice y las dos actas, en orden.
        String lista = cuerpo(secretariaA.hacer(get(ACTAS + "?anio=" + anio + "&estado=APROBADA")));
        assertThat((List<Integer>) JsonPath.read(lista, "$.elementos[*].numero")).containsExactly(2, 1);
        MvcResult libro = secretariaA.hacer(get(ACTAS + "/libro?anio=" + anio));
        assertThat(estado(libro)).as(cuerpo(libro)).isEqualTo(200);
        byte[] contenido = libro.getResponse().getContentAsByteArray();
        String texto = texto(contenido);
        assertThat(texto).contains("Libro de actas " + anio, "Acta 1/" + anio, "Acta 2/" + anio, "Acta n.º 1/" + anio,
                "Acta n.º 2/" + anio).doesNotContain("Del año pasado");
        assertThat(texto.indexOf("Acta n.º 1/" + anio)).isLessThan(texto.indexOf("Acta n.º 2/" + anio));
        try (PDDocument doc = Loader.loadPDF(contenido)) {
            assertThat(doc.getNumberOfPages()).isGreaterThanOrEqualTo(3);
        }
        // Un año sin actas aprobadas: 422.
        assertThat(estado(secretariaA.hacer(get(ACTAS + "/libro?anio=2001")))).isEqualTo(422);
    }

    // --- PDF -------------------------------------------------------------------------------------

    @Test
    void elPdfLlevaElLogotipoYElBorradorSuMarca() throws Exception {
        MvcResult logo = secretariaA.hacerConCsrf(multipart(HttpMethod.PUT, "/api/entidad/configuracion/logotipo")
                .file(new MockMultipartFile("fichero", "logo.png", "application/octet-stream", png())));
        assertThat(estado(logo)).as(cuerpo(logo)).isEqualTo(200);
        String id = actaBorrador(secretariaA, censoA, juntaA);
        guardar(id, "Acta con logotipo", "<h3>Asuntos</h3><ul><li>Uno</li><li><em>Dos</em></li></ul>"
                + "<p><a href=\"https://ejemplo.org/acta\">el enlace</a></p>");

        MvcResult borrador = secretariaA.hacer(get(ACTAS + "/" + id + "/pdf"));
        assertThat(estado(borrador)).isEqualTo(200);
        byte[] contenido = borrador.getResponse().getContentAsByteArray();
        assertThat(texto(contenido)).contains("BORRADOR", "Acta (borrador)", "Asuntos", "Uno", "Dos",
                "el enlace (https://ejemplo.org/acta)");
        assertThat(imagenes(contenido)).isEqualTo(1);

        aprobar(id, hoy, null);
        byte[] definitivo = secretariaA.hacer(get(ACTAS + "/" + id + "/pdf")).getResponse().getContentAsByteArray();
        assertThat(texto(definitivo)).doesNotContain("BORRADOR").contains("Acta n.º 1/" + anio);
        assertThat(imagenes(definitivo)).isEqualTo(1);

        // En una cofradía firma el Cofrade Mayor.
        String deB = actaAprobada(secretariaB, censoB, juntaB);
        byte[] pdfB = secretariaB.hacer(get(ACTAS + "/" + deB + "/pdf")).getResponse().getContentAsByteArray();
        assertThat(texto(pdfB)).contains("V.º B.º El Cofrade Mayor", "Cofradía B de prueba");
        assertThat(imagenes(pdfB)).isZero();
    }

    // --- Acceso cruzado --------------------------------------------------------------------------

    @Test
    void lasActasDeUnaEntidadNoSeVenNiSeTocanDesdeOtra() throws Exception {
        String aprobada = actaAprobada(secretariaA, censoA, juntaA);
        String borrador = actaBorrador(secretariaA, censoA, juntaA);
        String convocatoriaA = celebrada(secretariaA, censoA, juntaA);

        for (String id : List.of(aprobada, borrador)) {
            for (MvcResult r : List.of(
                    secretariaB.hacer(get(ACTAS + "/" + id)),
                    secretariaB.hacer(get(ACTAS + "/" + id + "/pdf")),
                    secretariaB.hacerConCsrf(json(put(ACTAS + "/" + id), datosActa("De B", "<p>B</p>", 0))),
                    secretariaB.hacerConCsrf(json(post(ACTAS + "/" + id + "/aprobar"), "{\"fecha\": \"" + hoy + "\"}")),
                    secretariaB.hacerConCsrf(json(post(ACTAS + "/" + id + "/diligencias"), "{\"texto\": \"B\"}")),
                    secretariaB.hacerConCsrf(delete(ACTAS + "/" + id)))) {
                assertThat(estado(r)).as(cuerpo(r)).isEqualTo(404);
            }
        }
        assertThat(estado(secretariaB.hacerConCsrf(post(CONVOCATORIAS + "/" + convocatoriaA + "/acta")))).isEqualTo(404);
        String listaB = cuerpo(secretariaB.hacer(get(ACTAS)));
        assertThat(listaB).doesNotContain(aprobada).doesNotContain(borrador);
        assertThat(cuerpo(secretariaB.hacer(get(ACTAS + "/pendientes")))).doesNotContain(convocatoriaA);
        assertThat(estado(secretariaB.hacer(get(ACTAS + "/libro?anio=" + anio)))).isEqualTo(422);
        // Nada ha cambiado en A.
        assertThat((String) JsonPath.read(cuerpo(secretariaA.hacer(get(ACTAS + "/" + borrador))), "$.estado"))
                .isEqualTo("BORRADOR");
        assertThat((List<String>) JsonPath.read(cuerpo(secretariaA.hacer(get(ACTAS + "/pendientes"))),
                "$[*].convocatoriaId")).containsExactly(convocatoriaA);
    }

    // --- Estados, validaciones y permisos --------------------------------------------------------

    @Test
    void validacionesYEstados() throws Exception {
        // Una convocatoria sin celebrar no tiene acta.
        hermano(censoA, "Uno", null);
        String convocada = crearConvocatoria(secretariaA, juntaA, LocalDate.now(MADRID).plusDays(10).toString());
        assertThat(estado(secretariaA.hacerConCsrf(post(CONVOCATORIAS + "/" + convocada + "/convocar")))).isEqualTo(200);
        assertThat(error(secretariaA.hacerConCsrf(post(CONVOCATORIAS + "/" + convocada + "/acta"))))
                .isEqualTo("estado_no_valido");
        assertThat(estado(secretariaA.hacerConCsrf(post(CONVOCATORIAS + "/" + UUID.randomUUID() + "/acta"))))
                .isEqualTo(404);

        String id = actaBorrador(secretariaA, censoA, juntaA);
        // Vacía no se aprueba.
        guardar(id, "Vacía", "<p>   </p>");
        assertThat(estado(aprobar(id, hoy, null))).isEqualTo(422);
        // HTML saneado.
        int version = guardar(id, "Con script", "<p onclick=\"x()\">Hola<script>alert(1)</script>"
                + "<a href=\"javascript:alert(1)\">enlace</a></p>");
        String cuerpo = JsonPath.read(cuerpo(secretariaA.hacer(get(ACTAS + "/" + id))), "$.cuerpo");
        assertThat(cuerpo).contains("Hola").doesNotContain("script").doesNotContain("onclick")
                .doesNotContain("javascript:");
        // Versión obsoleta: 409 conflicto.
        MvcResult obsoleta = secretariaA.hacerConCsrf(json(put(ACTAS + "/" + id), datosActa("X", "<p>X</p>", version - 1)));
        assertThat(estado(obsoleta)).isEqualTo(409);
        assertThat(error(obsoleta)).isEqualTo("conflicto");
        // Fecha de aprobación futura o anterior a la reunión: 422.
        assertThat(estado(aprobar(id, LocalDate.now(MADRID).plusDays(1).toString(), null))).isEqualTo(422);
        assertThat(estado(aprobar(id, LocalDate.now(MADRID).minusDays(1).toString(), null))).isEqualTo(422);
        // Título obligatorio.
        assertThat(estado(secretariaA.hacerConCsrf(json(put(ACTAS + "/" + id), datosActa(" ", "<p>X</p>", version)))))
                .isEqualTo(422);
        // Sin los nombres de asistentes, solo los totales.
        MvcResult sinNombres = secretariaA.hacerConCsrf(json(put(ACTAS + "/" + id), """
                {"titulo": "Sin nombres", "cuerpo": "<p>Texto</p>", "incluirAsistentes": false, "version": %d}"""
                .formatted(version)));
        assertThat(estado(sinNombres)).as(cuerpo(sinNombres)).isEqualTo(200);
        assertThat((List<String>) JsonPath.read(cuerpo(sinNombres), "$.reunion.asistentes")).isEmpty();
        assertThat((Integer) JsonPath.read(cuerpo(sinNombres), "$.reunion.presentes")).isEqualTo(1);
    }

    @Test
    void conVerSinEditarSoloLee() throws Exception {
        String id = actaBorrador(secretariaA, censoA, juntaA);
        Navegador lector = personaCon(entidadA, "SECRETARIA:VER");
        assertThat(estado(lector.hacer(get(ACTAS)))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(ACTAS + "/" + id)))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(ACTAS + "/" + id + "/pdf")))).isEqualTo(200);
        for (MvcResult r : List.of(
                lector.hacerConCsrf(json(put(ACTAS + "/" + id), datosActa("X", "<p>X</p>", 0))),
                lector.hacerConCsrf(json(post(ACTAS + "/" + id + "/aprobar"), "{\"fecha\": \"" + hoy + "\"}")),
                lector.hacerConCsrf(delete(ACTAS + "/" + id)))) {
            assertThat(estado(r)).isEqualTo(403);
        }
        Navegador sinPermiso = personaCon(entidadA, "CENSO:VER");
        assertThat(estado(sinPermiso.hacer(get(ACTAS)))).isEqualTo(403);
    }

    // --- Apoyo -----------------------------------------------------------------------------------

    /** Convocatoria celebrada hoy con un presente, un ausente y un excusado. */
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

    /** Guarda el borrador con la versión actual y devuelve la nueva. */
    private int guardar(String id, String titulo, String html) throws Exception {
        int version = JsonPath.read(cuerpo(secretariaA.hacer(get(ACTAS + "/" + id))), "$.version");
        MvcResult r = secretariaA.hacerConCsrf(json(put(ACTAS + "/" + id), datosActa(titulo, html, version)));
        assertThat(estado(r)).as(cuerpo(r)).isIn(200, 422);
        return estado(r) == 200 ? JsonPath.read(cuerpo(r), "$.version") : version;
    }

    private MvcResult aprobar(String id, String fecha, String aprobadaEn) throws Exception {
        String en = aprobadaEn == null ? "" : ", \"aprobadaEn\": \"" + aprobadaEn + "\"";
        return secretariaA.hacerConCsrf(json(post(ACTAS + "/" + id + "/aprobar"), "{\"fecha\": \"" + fecha + "\"" + en + "}"));
    }

    private static String datosActa(String titulo, String cuerpo, int version) {
        return """
                {"titulo": "%s", "cuerpo": "%s", "incluirAsistentes": true, "version": %d}"""
                .formatted(titulo, cuerpo.replace("\"", "\\\""), version);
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

    private static byte[] png() throws Exception {
        BufferedImage imagen = new BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        ImageIO.write(imagen, "png", salida);
        return salida.toByteArray();
    }

    private static String texto(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(doc);
        }
    }

    private static int imagenes(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            int total = 0;
            for (var nombre : doc.getPage(0).getResources().getXObjectNames()) {
                total++;
            }
            return total;
        }
    }

    private static String sha256(byte[] contenido) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contenido));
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
