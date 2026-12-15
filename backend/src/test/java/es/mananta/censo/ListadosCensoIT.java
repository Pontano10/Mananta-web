package es.mananta.censo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.Row;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Filtros avanzados, listado PDF y etiquetas del censo (S19). Todos los datos son ficticios. */
class ListadosCensoIT extends PruebaAccesoCruzado {

    private static final String LISTA = "/api/censo/hermanos";
    private static final String EXCEL = "/api/censo/exportacion";
    private static final String LISTADO = "/api/censo/listado";
    private static final String ETIQUETAS = "/api/censo/etiquetas";
    private static final String RECUENTO = "/api/censo/recuento";
    private static final String IBAN = "ES9121000418450200051332";
    private static final LocalDate HOY = LocalDate.now(ZoneId.of("Europe/Madrid"));

    private Navegador gestorA;
    private Navegador gestorB;

    @BeforeEach
    void gestores() throws Exception {
        AUTH.olvidarFallos();
        gestorA = personaCon(entidadA, "CENSO:EDITAR");
        gestorB = personaCon(entidadB, "CENSO:EDITAR");
    }

    /**
     * En A: 1 Abuelo (70 años, 30 de antigüedad, con dirección y cuenta), 2 Madre (40 años, 5 de antigüedad,
     * paga el Abuelo, con dirección), 3 Sinfecha (sin nacimiento, 30 de antigüedad, sin dirección) y 4 Baja (cumple
     * 66 hoy, alta hace 10 años y baja hace 2: 8 de antigüedad). En B, Bea y Blas cumplen los mismos filtros.
     */
    private void censo() throws Exception {
        String abuelo = crear(gestorA, 1, "Abuelo", HOY.minusYears(70), HOY.minusYears(30), "Calle Mayor 1", IBAN, null);
        crear(gestorA, 2, "Madre", HOY.minusYears(40), HOY.minusYears(5), "Calle Mayor 1", null, abuelo);
        crear(gestorA, 3, "Sinfecha", null, HOY.minusYears(30), null, null, null);
        String baja = crear(gestorA, 4, "Baja", HOY.minusYears(66), HOY.minusYears(10), "Plaza Ñ 3", null, null);
        assertThat(estado(gestorA.hacerConCsrf(post(LISTA + "/" + baja + "/baja").contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\": \"VOLUNTARIA\", \"fecha\": \"" + HOY.minusYears(2) + "\"}")))).isEqualTo(200);
        crear(gestorB, 1, "Bea", HOY.minusYears(70), HOY.minusYears(30), "Calle de B", null, null);
        crear(gestorB, 2, "Blas", null, HOY.minusYears(30), "Calle de B", null, null);
    }

    // --- Filtros ---------------------------------------------------------------------------------

    @Test
    void losFiltrosDeEdadAntiguedadYAccesoFuncionanSolosYCombinados() throws Exception {
        censo();
        assertThat(nombres(LISTA, "edadDesde", "65")).containsExactly("Abuelo", "Baja");
        assertThat(nombres(LISTA, "edadHasta", "65")).containsExactly("Madre");
        assertThat(nombres(LISTA, "edadDesde", "66", "edadHasta", "66")).containsExactly("Baja");
        assertThat(nombres(LISTA, "antiguedadDesde", "25")).containsExactly("Abuelo", "Sinfecha");
        assertThat(nombres(LISTA, "antiguedadHasta", "9")).containsExactly("Madre", "Baja");
        assertThat(nombres(LISTA, "antiguedadDesde", "8", "antiguedadHasta", "8")).containsExactly("Baja");
        assertThat(nombres(LISTA, "estado", "ACTIVO", "edadDesde", "65", "antiguedadDesde", "25"))
                .containsExactly("Abuelo");

        // La Madre tiene acceso (vinculada a la persona que gestiona A); en B, Bea también.
        vincular(entidadA, "Madre");
        vincular(entidadB, "Bea");
        assertThat(nombres(LISTA, "acceso", "CON_ACCESO")).containsExactly("Madre");
        assertThat(nombres(LISTA, "acceso", "SIN_ACCESO")).containsExactly("Abuelo", "Sinfecha", "Baja");
        assertThat(nombres(LISTA, "acceso", "INVITACION_PENDIENTE")).isEmpty();
        assertThat(nombres(LISTA, "acceso", "SIN_ACCESO", "edadDesde", "65")).containsExactly("Abuelo", "Baja");
    }

    @Test
    void elMismoFiltroDaLosMismosHermanosEnLaListaElExcelElListadoYLasEtiquetas() throws Exception {
        censo();
        String[] filtro = {"edadDesde", "65", "orden", "NOMBRE"};
        assertThat(nombres(LISTA, filtro)).containsExactly("Abuelo", "Baja");
        String excel = leerExcel(gestorA.hacer(con(get(EXCEL), filtro))).toString();
        assertThat(excel).contains("Abuelo", "Baja").doesNotContain("Madre", "Sinfecha", "Bea");
        String pdf = texto(gestorA.hacer(con(get(LISTADO), filtro)));
        assertThat(pdf).contains("Abuelo", "Baja").doesNotContain("Madre", "Sinfecha", "Bea");
        String etiquetas = texto(gestorA.hacer(con(get(ETIQUETAS), filtro)));
        assertThat(etiquetas).contains("Abuelo", "Baja", "Plaza Ñ 3").doesNotContain("Madre", "Sinfecha", "Bea");
    }

    @Test
    void losFiltrosSinSentidoSeRechazan() throws Exception {
        assertThat(error(gestorA.hacer(get(LISTA).param("edadDesde", "70").param("edadHasta", "60"))))
                .isEqualTo("validacion");
        assertThat(campo(gestorA.hacer(get(LISTA).param("antiguedadDesde", "-1")))).isEqualTo("antiguedadDesde");
        assertThat(campo(gestorA.hacer(get(EXCEL).param("edadHasta", "121")))).isEqualTo("edadHasta");
        assertThat(campo(gestorA.hacer(get(LISTA).param("acceso", "OTRO")))).isEqualTo("acceso");
    }

    // --- Listado PDF -----------------------------------------------------------------------------

    @Test
    void elListadoLlevaLasColumnasElegidasNuncaLaCuentaYQuedaAuditado() throws Exception {
        censo();
        MvcResult basico = gestorA.hacer(get(LISTADO).param("estado", "ACTIVO").param("titulo", "Junta de diciembre"));
        assertThat(estado(basico)).isEqualTo(200);
        assertThat(basico.getResponse().getContentType()).isEqualTo("application/pdf");
        assertThat(basico.getResponse().getHeader("Content-Disposition")).contains("listado-").contains(".pdf");
        String texto = texto(basico);
        assertThat(texto).contains("Junta de diciembre", "Apellidos y nombre", "Antigüedad (años)", "Prueba, Abuelo",
                "Solo de alta", "3 hermanos", "Página 1 de 1").doesNotContain("Baja", "1332", IBAN);
        try (PDDocument doc = Loader.loadPDF(basico.getResponse().getContentAsByteArray())) {
            assertThat(doc.getPage(0).getMediaBox().getWidth()).isLessThan(doc.getPage(0).getMediaBox().getHeight());
        }

        MvcResult ancho = gestorA.hacer(get(LISTADO).param("columnas",
                "NUMERO,NOMBRE,DNI,EDAD,DIRECCION,PAGADOR,ACCESO,CATEGORIA"));
        assertThat(texto(ancho)).contains("Calle Mayor 1", "1 · Abuelo Prueba", "Adulto", "Sin acceso");
        try (PDDocument doc = Loader.loadPDF(ancho.getResponse().getContentAsByteArray())) {
            assertThat(doc.getPage(0).getMediaBox().getWidth()).isGreaterThan(doc.getPage(0).getMediaBox().getHeight());
        }

        String auditoria = jdbc.queryForObject("""
                SELECT detalle::text FROM auditoria WHERE accion = 'censo.exportar' AND entidad_id = ?
                 AND detalle ->> 'formato' = 'PDF' ORDER BY instante DESC LIMIT 1""", String.class, entidadA);
        assertThat(auditoria).contains("\"filas\": 4", "\"columnas\": \"NUMERO,NOMBRE,DNI,EDAD,DIRECCION,PAGADOR,ACCESO,CATEGORIA\"")
                .doesNotContain("Calle Mayor", "Abuelo");
        assertThat(jdbc.queryForObject("""
                SELECT usuario_id IS NOT NULL FROM auditoria WHERE accion = 'censo.exportar' AND entidad_id = ?
                 ORDER BY instante DESC LIMIT 1""", Boolean.class, entidadA)).isTrue();
    }

    @Test
    void lasColumnasYElTituloSeValidan() throws Exception {
        censo();
        assertThat(campo(gestorA.hacer(get(LISTADO).param("columnas", "NUMERO,NUMERO")))).isEqualTo("columnas");
        assertThat(campo(gestorA.hacer(get(LISTADO).param("columnas",
                "NUMERO,NOMBRE,DNI,EDAD,DIRECCION,PAGADOR,ACCESO,CATEGORIA,EMAIL")))).isEqualTo("columnas");
        assertThat(estado(gestorA.hacer(get(LISTADO).param("columnas", "IBAN")))).isEqualTo(400);
        assertThat(campo(gestorA.hacer(get(LISTADO).param("titulo", "x".repeat(101))))).isEqualTo("titulo");
        MvcResult vacio = gestorA.hacer(get(LISTADO).param("buscar", "Nadie"));
        assertThat(estado(vacio)).isEqualTo(422);
        assertThat(error(vacio)).isEqualTo("listado_vacio");
    }

    // --- Etiquetas -------------------------------------------------------------------------------

    @Test
    void lasEtiquetasSaltanALosQueNoTienenDireccionYPuedenIrUnaPorFamilia() throws Exception {
        censo();
        String recuento = cuerpo(gestorA.hacer(get(RECUENTO)));
        assertThat((Integer) JsonPath.read(recuento, "$.total")).isEqualTo(4);
        assertThat((Integer) JsonPath.read(recuento, "$.sinDireccion")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(recuento, "$.etiquetas")).isEqualTo(3);
        String porFamilia = cuerpo(gestorA.hacer(get(RECUENTO).param("porFamilia", "true")));
        assertThat((Integer) JsonPath.read(porFamilia, "$.etiquetas")).isEqualTo(2);

        MvcResult todas = gestorA.hacer(get(ETIQUETAS).param("inicio", "24"));
        assertThat(estado(todas)).isEqualTo(200);
        try (PDDocument doc = Loader.loadPDF(todas.getResponse().getContentAsByteArray())) {
            // Empieza en la última posición: la primera hoja lleva una y la segunda las otras dos.
            assertThat(doc.getNumberOfPages()).isEqualTo(2);
        }
        assertThat(texto(todas)).contains("Abuelo Prueba", "Madre Prueba", "Baja Prueba", "41500 Pueblo")
                .doesNotContain("Sinfecha");

        String familia = texto(gestorA.hacer(get(ETIQUETAS).param("porFamilia", "true")));
        assertThat(familia).contains("Abuelo Prueba", "Baja Prueba").doesNotContain("Madre");
        assertThat(jdbc.queryForObject("""
                SELECT detalle::text FROM auditoria WHERE accion = 'censo.exportar' AND entidad_id = ?
                 AND detalle ->> 'formato' = 'ETIQUETAS' ORDER BY instante DESC LIMIT 1""", String.class, entidadA))
                .contains("\"filas\": 2", "\"porFamilia\": true", "\"sinDireccion\": 1");

        assertThat(campo(gestorA.hacer(get(ETIQUETAS).param("inicio", "25")))).isEqualTo("inicio");
        assertThat(campo(gestorA.hacer(get(ETIQUETAS).param("buscar", "Sinfecha")))).isEqualTo("direccion");
    }

    // --- Límites ---------------------------------------------------------------------------------

    @Test
    void masDeCincoMilHermanosNoSeSacanDeUnaVez() throws Exception {
        String primero = crear(gestorA, 1, "Uno", null, HOY.minusYears(1), null, null, null);
        String columnas = jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns WHERE table_name = 'hermano' ORDER BY ordinal_position""",
                String.class).stream().collect(Collectors.joining(", "));
        String valores = Arrays.stream(columnas.split(", "))
                .map(c -> switch (c) {
                    case "id" -> "gen_random_uuid()";
                    case "numero" -> "numero + g";
                    default -> c;
                })
                .collect(Collectors.joining(", "));
        jdbc.update("INSERT INTO hermano (" + columnas + ") SELECT " + valores
                + " FROM hermano CROSS JOIN generate_series(1, 5000) g WHERE id = ?", UUID.fromString(primero));
        MvcResult resultado = gestorA.hacer(get(LISTADO));
        assertThat(estado(resultado)).isEqualTo(422);
        assertThat(error(resultado)).isEqualTo("demasiadas_filas");
        assertThat(error(gestorA.hacer(get(EXCEL)))).isEqualTo("demasiadas_filas");
        assertThat((Integer) JsonPath.read(cuerpo(gestorA.hacer(get(RECUENTO))), "$.total")).isEqualTo(5001);
        assertThat(estado(gestorA.hacer(get(LISTADO).param("buscar", "1")))).isEqualTo(200);
    }

    @Test
    void sacarListadosDemasiadasVecesSeguidasSeLimita() throws Exception {
        crear(gestorA, 1, "Uno", null, HOY.minusYears(1), "Calle 1", null, null);
        for (int i = 0; i < ExportacionCensoService.EXPORTACIONES_POR_MINUTO; i++) {
            assertThat(estado(gestorA.hacer(get(i % 2 == 0 ? LISTADO : ETIQUETAS)))).isEqualTo(200);
        }
        MvcResult limitada = gestorA.hacer(get(EXCEL));
        assertThat(estado(limitada)).isEqualTo(429);
        assertThat(error(limitada)).isEqualTo("demasiadas_peticiones");
    }

    // --- Autorización y acceso cruzado -----------------------------------------------------------

    @Test
    void conPermisoDeVerSeSacaTodoYSinCensoNada() throws Exception {
        crear(gestorA, 1, "Uno", null, HOY.minusYears(1), "Calle 1", null, null);
        Navegador lector = personaCon(entidadA, "CENSO:VER");
        for (String ruta : List.of(LISTA, EXCEL, LISTADO, ETIQUETAS, RECUENTO)) {
            assertThat(estado(lector.hacer(get(ruta).param("antiguedadHasta", "100")))).as(ruta).isEqualTo(200);
        }
        Navegador sinCenso = personaCon(entidadA, "TABLON:VER");
        for (String ruta : List.of(LISTA, EXCEL, LISTADO, ETIQUETAS, RECUENTO)) {
            assertThat(estado(sinCenso.hacer(get(ruta)))).as(ruta).isEqualTo(403);
        }
    }

    @Test
    void ningunListadoDeANiSuRecuentoIncluyeHermanosDeB() throws Exception {
        censo();
        vincular(entidadB, "Bea");
        String[] filtro = {"antiguedadDesde", "25"};
        assertThat(nombres(LISTA, filtro)).containsExactly("Abuelo", "Sinfecha");
        assertThat((Integer) JsonPath.read(cuerpo(gestorA.hacer(con(get(RECUENTO), filtro))), "$.total")).isEqualTo(2);
        assertThat(leerExcel(gestorA.hacer(con(get(EXCEL), filtro))).toString()).doesNotContain("Bea", "Blas");
        assertThat(texto(gestorA.hacer(con(get(LISTADO), filtro)))).doesNotContain("Bea", "Blas");
        assertThat(texto(gestorA.hacer(con(get(ETIQUETAS), filtro)))).doesNotContain("Bea", "Blas", "Calle de B");
        // La membresía de Bea en B no cuenta como acceso en A.
        assertThat(nombres(LISTA, "acceso", "CON_ACCESO")).isEmpty();
        // Y B ve solo lo suyo con el mismo filtro.
        assertThat(nombresDe(gestorB, LISTA, filtro)).containsExactly("Bea", "Blas");
    }

    // --- Utilidades ------------------------------------------------------------------------------

    private String crear(Navegador navegador, int numero, String nombre, LocalDate nacimiento, LocalDate alta,
            String direccion, String iban, String pagador) throws Exception {
        StringBuilder json = new StringBuilder("{\"numero\": ").append(numero)
                .append(", \"nombre\": \"").append(nombre).append("\", \"apellido1\": \"Prueba\"")
                .append(", \"fechaAlta\": \"").append(alta).append('"');
        if (nacimiento != null) {
            json.append(", \"fechaNacimiento\": \"").append(nacimiento).append('"');
        }
        if (direccion != null) {
            json.append(", \"direccion\": \"").append(direccion)
                    .append("\", \"codigoPostal\": \"41500\", \"localidad\": \"Pueblo\", \"provincia\": \"Provincia\"");
        }
        if (iban != null) {
            json.append(", \"iban\": \"").append(iban).append('"');
        }
        if (pagador != null) {
            json.append(", \"pagadorId\": \"").append(pagador).append('"');
        }
        json.append('}');
        MvcResult resultado = navegador.hacerConCsrf(post(LISTA).contentType(MediaType.APPLICATION_JSON).content(json.toString()));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(201);
        return JsonPath.read(cuerpo(resultado), "$.id");
    }

    /** Vincula la ficha a la membresía de la persona que gestiona la entidad. */
    private void vincular(UUID entidad, String nombre) {
        UUID hermano = jdbc.queryForObject("SELECT id FROM hermano WHERE entidad_id = ? AND nombre = ?", UUID.class,
                entidad, nombre);
        jdbc.update("""
                UPDATE membresia SET hermano_id = ? WHERE id = (
                  SELECT id FROM membresia WHERE entidad_id = ? AND hermano_id IS NULL AND estado = 'ACTIVA' LIMIT 1)""",
                hermano, entidad);
    }

    private List<String> nombres(String ruta, String... parametros) throws Exception {
        return nombresDe(gestorA, ruta, parametros);
    }

    private static List<String> nombresDe(Navegador navegador, String ruta, String... parametros) throws Exception {
        MvcResult resultado = navegador.hacer(con(get(ruta), parametros));
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(200);
        return JsonPath.read(cuerpo(resultado), "$.elementos[*].nombre");
    }

    private static MockHttpServletRequestBuilder con(MockHttpServletRequestBuilder peticion, String... parametros) {
        for (int i = 0; i < parametros.length; i += 2) {
            peticion.param(parametros[i], parametros[i + 1]);
        }
        return peticion;
    }

    private static String texto(MvcResult resultado) throws Exception {
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(200);
        try (PDDocument doc = Loader.loadPDF(resultado.getResponse().getContentAsByteArray())) {
            return new PDFTextStripper().getText(doc);
        }
    }

    private static List<List<String>> leerExcel(MvcResult resultado) throws Exception {
        assertThat(estado(resultado)).isEqualTo(200);
        try (ReadableWorkbook libro = new ReadableWorkbook(
                new ByteArrayInputStream(resultado.getResponse().getContentAsByteArray()))) {
            List<List<String>> filas = new ArrayList<>();
            for (Row fila : libro.getFirstSheet().read()) {
                List<String> celdas = new ArrayList<>();
                for (int i = 0; i < fila.getCellCount(); i++) {
                    celdas.add(fila.getCellText(i));
                }
                filas.add(celdas);
            }
            return filas;
        }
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
        assertThat(estado(resultado)).as(cuerpo(resultado)).isEqualTo(422);
        return JsonPath.read(cuerpo(resultado), "$.campos[0].campo");
    }
}
