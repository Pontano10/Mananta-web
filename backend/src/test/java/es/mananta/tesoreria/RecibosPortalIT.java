package es.mananta.tesoreria;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** «Mis recibos» en el portal del hermano (S32): quién ve qué recibo y qué datos se muestran. */
class RecibosPortalIT extends PruebaAccesoCruzado {

    private static final String BASE = "/api/tesoreria";
    private static final String HERMANOS = "/api/censo/hermanos";
    private static final String PORTAL = "/api/portal/recibos";
    private static final int EJERCICIO = LocalDate.now(ZoneId.of("Europe/Madrid")).getYear();
    private static final String FECHA = EJERCICIO + "-01-15";

    private Navegador tesorero;
    private Navegador tesoreroB;

    @BeforeEach
    void tesoreros() throws Exception {
        AUTH.olvidarFallos();
        tesorero = personaCon(entidadA, "TESORERIA:EDITAR", "CENSO:EDITAR");
        tesoreroB = personaCon(entidadB, "TESORERIA:EDITAR", "CENSO:EDITAR");
    }

    // --- Regla de visibilidad ------------------------------------------------------------------------

    @Test
    void elPagadorVeLosSuyosYLosDeSusDependientesYNadieMasLosVe() throws Exception {
        String padre = crear(tesorero, "Padre", null);
        String hijo = crear(tesorero, "Hijo", padre);
        String hija = crear(tesorero, "Hija", padre);
        String ajeno = crear(tesorero, "Ajeno", null);
        emitir(tesorero, "Salida", "10.00", padre, hijo, hija, ajeno);
        String rPadre = reciboDe(padre);
        String rHijo = reciboDe(hijo);
        String rHija = reciboDe(hija);
        String rAjeno = reciboDe(ajeno);

        Navegador elPadre = hermanoCon(entidadA, padre);
        Navegador elHijo = hermanoCon(entidadA, hijo);
        Navegador elAjeno = hermanoCon(entidadA, ajeno);

        assertThat(ids(elPadre)).containsExactlyInAnyOrder(rPadre, rHijo, rHija);
        assertThat(ids(elHijo)).containsExactly(rHijo);
        assertThat(ids(elAjeno)).containsExactly(rAjeno);

        MvcResult delHijo = elPadre.hacer(get(PORTAL + "/" + rHijo));
        assertThat(estado(delHijo)).as(cuerpo(delHijo)).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(cuerpo(delHijo), "$.recibo.propio")).isFalse();
        assertThat((String) JsonPath.read(cuerpo(delHijo), "$.recibo.hermanoNombre")).startsWith("Hijo");
        assertThat((Boolean) JsonPath.read(cuerpo(elHijo.hacer(get(PORTAL + "/" + rHijo))), "$.recibo.propio")).isTrue();

        // Ni el hijo ve los de su hermana ni el ajeno los de la familia: mismo 404 que uno inexistente.
        for (String[] caso : List.of(new String[] { "hijo", rHija }, new String[] { "ajeno", rHijo },
                new String[] { "ajeno", UUID.randomUUID().toString() })) {
            Navegador quien = caso[0].equals("hijo") ? elHijo : elAjeno;
            MvcResult detalle = quien.hacer(get(PORTAL + "/" + caso[1]));
            assertThat(estado(detalle)).isEqualTo(404);
            assertThat(error(detalle)).isEqualTo("no_encontrado");
            assertThat(estado(quien.hacer(get(PORTAL + "/" + caso[1] + "/pdf")))).isEqualTo(404);
        }
    }

    @Test
    void cuentaElPagadorFijadoEnElReciboNoElActual() throws Exception {
        String padre = crear(tesorero, "PadreAntiguo", null);
        String hijo = crear(tesorero, "HijoQueCambia", padre);
        emitir(tesorero, "Primera", "10.00", hijo);
        String antiguo = reciboDe(hijo);

        quitarPagador(tesorero, hijo);
        emitir(tesorero, "Segunda", "15.00", hijo);
        String nuevo = jdbc.queryForObject("SELECT id::text FROM recibo WHERE hermano_id = ? AND id <> ?", String.class,
                UUID.fromString(hijo), UUID.fromString(antiguo));

        Navegador elPadre = hermanoCon(entidadA, padre);
        Navegador elHijo = hermanoCon(entidadA, hijo);
        assertThat(ids(elPadre)).containsExactly(antiguo);
        assertThat(ids(elHijo)).containsExactlyInAnyOrder(antiguo, nuevo);
        assertThat(estado(elPadre.hacer(get(PORTAL + "/" + nuevo)))).isEqualTo(404);
    }

    // --- Estados, resumen y filtros ------------------------------------------------------------------

    @Test
    void losAnuladosNoSeVenYElResumenCuentaParcialesYPendientes() throws Exception {
        String h = crear(tesorero, "Resumen", null);
        emitir(tesorero, "Cuota A", "30.00", h);
        emitir(tesorero, "Cuota B", "20.00", h);
        emitir(tesorero, "Cuota C", "5.00", h);
        List<String> suyos = jdbc.queryForList("SELECT id::text FROM recibo WHERE hermano_id = ? ORDER BY importe DESC",
                String.class, UUID.fromString(h));
        String a = suyos.get(0);
        String b = suyos.get(1);
        String c = suyos.get(2);
        cobrar(tesorero, a, "{\"importe\": 10.00, \"medio\": \"EFECTIVO\", \"nota\": \"Nota interna de ventanilla\"}");
        cobrar(tesorero, b, "{\"medio\": \"TRANSFERENCIA\"}");
        MvcResult anulado = tesorero.hacerConCsrf(json(post(BASE + "/recibos/" + c + "/anulacion"),
                "{\"motivo\": \"Motivo interno\", \"version\": " + fila(c, "version") + "}"));
        assertThat(estado(anulado)).as(cuerpo(anulado)).isEqualTo(200);

        Navegador hermano = hermanoCon(entidadA, h);
        assertThat(ids(hermano)).containsExactlyInAnyOrder(a, b);
        MvcResult resumen = hermano.hacer(get(PORTAL + "/resumen"));
        assertThat(estado(resumen)).isEqualTo(200);
        assertThat(((Number) JsonPath.read(cuerpo(resumen), "$.pendientes")).longValue()).isEqualTo(1);
        assertThat(new BigDecimal(JsonPath.read(cuerpo(resumen), "$.importePendiente").toString()))
                .isEqualByComparingTo("20.00");

        MvcResult pendientes = hermano.hacer(get(PORTAL).param("soloPendientes", "true"));
        assertThat((List<String>) JsonPath.read(cuerpo(pendientes), "$.elementos[*].id")).containsExactly(a);
        assertThat((String) JsonPath.read(cuerpo(pendientes), "$.elementos[0].estado")).isEqualTo("PARCIAL");
        assertThat(new BigDecimal(JsonPath.read(cuerpo(pendientes), "$.resumen.importePendiente").toString()))
                .isEqualByComparingTo("20.00");

        MvcResult otroAnio = hermano.hacer(get(PORTAL).param("ejercicio", String.valueOf(EJERCICIO - 1)));
        assertThat(((Number) JsonPath.read(cuerpo(otroAnio), "$.total")).longValue()).isZero();
        assertThat((List<Integer>) JsonPath.read(cuerpo(otroAnio), "$.ejercicios")).containsExactly(EJERCICIO);
        assertThat(estado(hermano.hacer(get(PORTAL).param("ejercicio", "1900")))).isEqualTo(400);

        assertThat(estado(hermano.hacer(get(PORTAL + "/" + c)))).isEqualTo(404);
        assertThat(estado(hermano.hacer(get(PORTAL + "/" + c + "/pdf")))).isEqualTo(404);
    }

    @Test
    void elDetalleMuestraSoloPagosVigentesSinNotasYElPdfTampoco() throws Exception {
        String h = crear(tesorero, "Detalle", null);
        emitir(tesorero, "Lotería", "40.00", h);
        String recibo = reciboDe(h);
        cobrar(tesorero, recibo, "{\"importe\": 15.00, \"medio\": \"EFECTIVO\", \"nota\": \"NotaSecreta\"}");
        cobrar(tesorero, recibo, "{\"importe\": 5.00, \"medio\": \"TRANSFERENCIA\"}");
        String segundo = jdbc.queryForObject("SELECT id::text FROM cobro WHERE recibo_id = ? AND importe = 5.00",
                String.class, UUID.fromString(recibo));
        MvcResult anular = tesorero.hacerConCsrf(json(post(BASE + "/cobros/" + segundo + "/anulacion"),
                "{\"motivo\": \"MotivoSecreto\"}"));
        assertThat(estado(anular)).as(cuerpo(anular)).isEqualTo(200);

        Navegador hermano = hermanoCon(entidadA, h);
        MvcResult detalle = hermano.hacer(get(PORTAL + "/" + recibo));
        assertThat(estado(detalle)).isEqualTo(200);
        assertThat((List<Object>) JsonPath.read(cuerpo(detalle), "$.pagos")).hasSize(1);
        assertThat((String) JsonPath.read(cuerpo(detalle), "$.pagos[0].medio")).isEqualTo("EFECTIVO");
        assertThat(cuerpo(detalle)).doesNotContain("NotaSecreta").doesNotContain("MotivoSecreto")
                .doesNotContain("\"version\"");
        assertThat(new BigDecimal(JsonPath.read(cuerpo(detalle), "$.recibo.pendiente").toString()))
                .isEqualByComparingTo("25.00");

        MvcResult pdf = hermano.hacer(get(PORTAL + "/" + recibo + "/pdf"));
        assertThat(estado(pdf)).isEqualTo(200);
        assertThat(pdf.getResponse().getContentType()).isEqualTo("application/pdf");
        try (var doc = org.apache.pdfbox.Loader.loadPDF(pdf.getResponse().getContentAsByteArray())) {
            String texto = new org.apache.pdfbox.text.PDFTextStripper().getText(doc);
            assertThat(texto).contains("Detalle").contains("40,00").contains("15,00")
                    .doesNotContain("NotaSecreta").doesNotContain("MotivoSecreto");
        }
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM auditoria WHERE entidad_id = ? AND accion = 'recibo.pdf_portal' AND recurso_id = ?""",
                Long.class, entidadA, recibo)).isEqualTo(1);
    }

    // --- Acceso cruzado, sesión sin ficha y límites --------------------------------------------------

    @Test
    void ningunHermanoVeRecibosDeOtraEntidad() throws Exception {
        String enB = crear(tesoreroB, "DeB", null);
        emitir(tesoreroB, "Cuota B", "10.00", enB);
        String reciboB = reciboDe(enB);
        String enA = crear(tesorero, "DeA", null);
        emitir(tesorero, "Cuota A", "10.00", enA);

        Navegador hermanoA = hermanoCon(entidadA, enA);
        assertThat(ids(hermanoA)).doesNotContain(reciboB).hasSize(1);
        assertThat(estado(hermanoA.hacer(get(PORTAL + "/" + reciboB)))).isEqualTo(404);
        assertThat(estado(hermanoA.hacer(get(PORTAL + "/" + reciboB + "/pdf")))).isEqualTo(404);
        assertThat(new BigDecimal(JsonPath.read(cuerpo(hermanoA.hacer(get(PORTAL + "/resumen"))), "$.importePendiente")
                .toString())).isEqualByComparingTo("10.00");
    }

    @Test
    void sinFichaVinculadaDevuelveSinFichaYNoDatos() throws Exception {
        Navegador sinFicha = personaCon(entidadA);
        for (String ruta : List.of(PORTAL, PORTAL + "/resumen", PORTAL + "/" + UUID.randomUUID())) {
            MvcResult r = sinFicha.hacer(get(ruta));
            assertThat(estado(r)).as(ruta).isEqualTo(404);
            assertThat(error(r)).isEqualTo("sin_ficha");
        }
    }

    @Test
    void elPdfDelPortalTieneLimiteDeDescargas() throws Exception {
        String h = crear(tesorero, "Limite", null);
        emitir(tesorero, "Cuota", "1.00", h);
        String recibo = reciboDe(h);
        Navegador hermano = hermanoCon(entidadA, h);
        int ultimo = 0;
        for (int i = 0; i <= ReciboPdfService.DESCARGAS_POR_MINUTO; i++) {
            ultimo = estado(hermano.hacer(get(PORTAL + "/" + recibo + "/pdf")));
        }
        assertThat(ultimo).isEqualTo(429);
    }

    // --- Utilidades ----------------------------------------------------------------------------------

    private List<String> ids(Navegador n) throws Exception {
        MvcResult r = n.hacer(get(PORTAL));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        return JsonPath.read(cuerpo(r), "$.elementos[*].id");
    }

    /** Emite una cuota extraordinaria de un plazo para los hermanos dados. */
    private void emitir(Navegador n, String concepto, String importe, String... hermanos) throws Exception {
        String lista = String.join("\", \"", hermanos);
        MvcResult r = n.hacerConCsrf(json(post(BASE + "/extraordinarias"), """
                {"concepto": "%s", "importe": %s, "fechaCargo": "%s", "plazos": 1, "alcance": "HERMANOS",
                 "hermanos": ["%s"]}""".formatted(concepto, importe, FECHA, lista)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        String cuota = JsonPath.read(cuerpo(r), "$.cuota.id");
        MvcResult e = n.hacerConCsrf(post(BASE + "/extraordinarias/" + cuota + "/emision"));
        assertThat(estado(e)).as(cuerpo(e)).isEqualTo(200);
    }

    private String reciboDe(String hermano) {
        return jdbc.queryForObject("SELECT id::text FROM recibo WHERE hermano_id = ? ORDER BY numero LIMIT 1",
                String.class, UUID.fromString(hermano));
    }

    private MvcResult cobrar(Navegador n, String recibo, String cuerpo) throws Exception {
        String conVersion = cuerpo.replaceFirst("\\}$", ", \"version\": " + fila(recibo, "version") + "}");
        MvcResult r = n.hacerConCsrf(json(post(BASE + "/recibos/" + recibo + "/cobros"), conVersion));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        return r;
    }

    private String fila(String recibo, String columna) {
        return jdbc.queryForObject("SELECT " + columna + "::text FROM recibo WHERE id = ?", String.class,
                UUID.fromString(recibo));
    }

    private String crear(Navegador n, String nombre, String pagador) throws Exception {
        String p = pagador == null ? "" : ", \"pagadorId\": \"" + pagador + "\"";
        MvcResult r = n.hacerConCsrf(json(post(HERMANOS), """
                {"nombre": "%s", "apellido1": "Prueba", "fechaAlta": "2020-01-10"%s}""".formatted(nombre, p)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
    }

    private void quitarPagador(Navegador n, String hermano) throws Exception {
        String nombre = jdbc.queryForObject("SELECT nombre FROM hermano WHERE id = ?", String.class,
                UUID.fromString(hermano));
        MvcResult r = n.hacerConCsrf(json(put(HERMANOS + "/" + hermano), """
                {"nombre": "%s", "apellido1": "Prueba", "fechaAlta": "2020-01-10"}""".formatted(nombre)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT pagador_id FROM hermano WHERE id = ?", UUID.class,
                UUID.fromString(hermano))).isNull();
    }

    /** Persona con acceso (perfil Hermano, sin permisos de matriz) vinculada a la ficha. */
    private Navegador hermanoCon(UUID entidad, String hermanoId) throws Exception {
        Persona persona = Persona.nueva("Hermano " + hermanoId.substring(0, 8), "hermano");
        UUID usuario = datos.usuarioEn(persona, entidad);
        datos.perfil(usuario, entidad, "HERMANO");
        jdbc.update("UPDATE membresia SET hermano_id = ? WHERE usuario_id = ? AND entidad_id = ?",
                UUID.fromString(hermanoId), usuario, entidad);
        return entrar(persona, entidad);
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
