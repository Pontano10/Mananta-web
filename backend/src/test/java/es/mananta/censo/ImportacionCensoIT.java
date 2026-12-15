package es.mananta.censo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.Row;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Importación y exportación del censo (S18). Todos los datos son ficticios. */
class ImportacionCensoIT extends PruebaAccesoCruzado {

    private static final String VALIDAR = "/api/censo/importacion/validacion";
    private static final String IMPORTAR = "/api/censo/importacion";
    private static final String PLANTILLA = "/api/censo/importacion/plantilla";
    private static final String EXPORTAR = "/api/censo/exportacion";
    private static final String IBAN = "ES9121000418450200051332";
    private static final List<Object> ENCABEZADO = List.of("Número", "Nombre", "Primer apellido", "DNI/NIE",
            "Fecha de nacimiento", "IBAN", "Número del pagador", "Referencia del mandato", "Fecha de firma del mandato",
            "Categoría");

    private Navegador gestorA;
    private Navegador gestorB;

    @BeforeEach
    void gestores() throws Exception {
        AUTH.olvidarFallos();
        gestorA = personaCon(entidadA, "CENSO:EDITAR");
        gestorB = personaCon(entidadB, "CENSO:EDITAR");
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void unFicheroConErroresNoImportaNadaYExplicaCadaError() throws Exception {
        byte[] fichero = FicherosPrueba.xlsx(List.of(ENCABEZADO,
                List.of(1, "Ana", "Ruiz", "", "", "", "", "", "", ""),
                List.of(2, "", "Pérez", "", "31/02/1990", "", "", "", "", ""),
                List.of(3, "Eva", "Gil", "", "", "", 99, "", "", "Inexistente")));

        MvcResult validacion = validar(gestorA, fichero);
        assertThat(estado(validacion)).isEqualTo(200);
        String informe = cuerpo(validacion);
        assertThat((Integer) JsonPath.read(informe, "$.nuevas")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(informe, "$.conErrores")).isEqualTo(2);
        assertThat((List<String>) JsonPath.read(informe, "$.errores[*].columna")).containsExactlyInAnyOrder("nombre",
                "fechaNacimiento", "categoria", "numeroPagador");
        assertThat((List<Integer>) JsonPath.read(informe, "$.errores[?(@.columna == 'nombre')].fila")).containsExactly(3);

        MvcResult importacion = importar(gestorA, fichero, JsonPath.read(informe, "$.huella"));
        assertThat(estado(importacion)).isEqualTo(422);
        assertThat(error(importacion)).isEqualTo("importacion_con_errores");
        assertThat((Integer) JsonPath.read(cuerpo(importacion), "$.informe.conErrores")).isEqualTo(2);
        assertThat(hermanosDe(entidadA)).isZero();
    }

    @Test
    void importarElMismoFicheroDosVecesNoDuplicaHermanos() throws Exception {
        byte[] fichero = FicherosPrueba.xlsx(List.of(ENCABEZADO,
                List.of(10, "Padre", "Gil", "12345678Z", LocalDate.of(1970, 1, 2), IBAN, "", "PADRE-01",
                        "01/03/2020", ""),
                List.of(11, "Hija", "Gil", "", "", "", 10, "", "", "Menor"),
                List.of("", "Nieta", "Gil", "", "", "", "", "", "", "")));

        String huella = huellaValida(gestorA, fichero, 3, 0);
        MvcResult primera = importar(gestorA, fichero, huella);
        assertThat(estado(primera)).as(cuerpo(primera)).isEqualTo(200);
        assertThat((Integer) JsonPath.read(cuerpo(primera), "$.creados")).isEqualTo(3);
        assertThat(hermanosDe(entidadA)).isEqualTo(3);

        // Lo dado de alta es igual que un alta manual: periodo abierto, pagador, categoría y mandato.
        UUID padre = idDeNumero(entidadA, 10);
        assertThat(jdbc.queryForObject("SELECT pagador_id FROM hermano WHERE entidad_id = ? AND numero = 11",
                UUID.class, entidadA)).isEqualTo(padre);
        assertThat(jdbc.queryForObject("""
                SELECT c.nombre FROM hermano h JOIN categoria_cuota c ON c.id = h.categoria_cuota_id
                 WHERE h.entidad_id = ? AND h.numero = 11""", String.class, entidadA)).isEqualTo("Menor");
        assertThat(jdbc.queryForObject("SELECT numero FROM hermano WHERE entidad_id = ? AND nombre = 'Nieta'",
                Integer.class, entidadA)).isEqualTo(12);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM hermano_periodo WHERE entidad_id = ?", Long.class,
                entidadA)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT referencia || '/' || estado FROM mandato_sepa WHERE hermano_id = ?",
                String.class, padre)).isEqualTo("PADRE-01/VIGENTE");
        String auditoria = jdbc.queryForObject(
                "SELECT detalle::text FROM auditoria WHERE accion = 'censo.importar' AND entidad_id = ?", String.class,
                entidadA);
        assertThat(auditoria).contains("\"creados\": 3").doesNotContain("12345678Z").doesNotContain(IBAN);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE accion = 'hermano.crear' AND entidad_id = ?",
                Long.class, entidadA)).isEqualTo(3);

        // La segunda vez todo está ya en el censo: no se crea nadie.
        String otraVez = huellaValida(gestorA, fichero, 0, 3);
        MvcResult segunda = importar(gestorA, fichero, otraVez);
        assertThat((Integer) JsonPath.read(cuerpo(segunda), "$.creados")).isZero();
        assertThat((Integer) JsonPath.read(cuerpo(segunda), "$.omitidos")).isEqualTo(3);
        assertThat(hermanosDe(entidadA)).isEqualTo(3);
    }

    @Test
    void soloSeImportaElFicheroQueSeValido() throws Exception {
        byte[] fichero = FicherosPrueba.csv("Nombre;Primer apellido\nAna;Ruiz\n");
        String huella = huellaValida(gestorA, fichero, 1, 0);
        byte[] otro = FicherosPrueba.csv("Nombre;Primer apellido\nAna;Ruiz\nLuis;Pérez\n");
        MvcResult resultado = importar(gestorA, otro, huella);
        assertThat(estado(resultado)).isEqualTo(409);
        assertThat(error(resultado)).isEqualTo("fichero_distinto");
        assertThat(hermanosDe(entidadA)).isZero();
    }

    @Test
    void dosImportacionesALaVezNoDuplicanHermanos() throws Exception {
        StringBuilder csv = new StringBuilder("Nombre;Primer apellido\n");
        for (int i = 0; i < 40; i++) {
            csv.append("Hermano").append(i).append(";Prueba\n");
        }
        byte[] fichero = FicherosPrueba.csv(csv.toString());
        String huella = huellaValida(gestorA, fichero, 40, 0);
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        List<MvcResult> resultados = new ArrayList<>();
        try {
            List<Callable<MvcResult>> tareas = List.of(() -> importar(gestorA, fichero, huella),
                    () -> importar(gestorA, fichero, huella));
            for (Future<MvcResult> f : hilos.invokeAll(tareas)) {
                resultados.add(f.get());
            }
        } finally {
            hilos.shutdown();
        }
        assertThat(resultados).extracting(ImportacionCensoIT::estado).contains(200);
        for (MvcResult r : resultados) {
            if (estado(r) != 200) {
                assertThat(error(r)).isEqualTo("importacion_en_curso");
            }
        }
        assertThat(hermanosDe(entidadA)).isEqualTo(40);
    }

    // --- Plantilla y exportación -----------------------------------------------------------------

    @Test
    void laPlantillaTraeLasColumnasYRellenadaSeImportaSinErrores() throws Exception {
        MvcResult descarga = gestorA.hacer(get(PLANTILLA));
        assertThat(estado(descarga)).isEqualTo(200);
        assertThat(descarga.getResponse().getHeader("Content-Disposition")).contains("plantilla-censo.xlsx");
        byte[] plantilla = descarga.getResponse().getContentAsByteArray();
        List<String> encabezado;
        try (ReadableWorkbook libro = new ReadableWorkbook(new ByteArrayInputStream(plantilla))) {
            Row primera = libro.getFirstSheet().read().getFirst();
            encabezado = primera.stream().map(c -> c.getText()).toList();
            assertThat(libro.getSheets().map(s -> s.getName()).toList()).containsExactly("Hermanos", "Instrucciones");
            assertThat(libro.getSheets().toList().get(1).read().stream().map(r -> r.getCellText(0)).toList())
                    .contains("Adulto", "Menor", "Jubilado");
        }
        assertThat(encabezado).hasSize(ColumnaImportacion.values().length).contains("Nombre", "Primer apellido");

        List<Object> fila = new ArrayList<>();
        for (String columna : encabezado) {
            fila.add(switch (columna) {
                case "Nombre" -> "Ana";
                case "Primer apellido" -> "Ruiz";
                case "Fecha de alta" -> "01/01/2015";
                case "Sexo" -> "Mujer";
                case "IBAN" -> IBAN;
                case "Referencia del mandato" -> "ANA-01";
                case "Fecha de firma del mandato" -> "02/01/2015";
                default -> "";
            });
        }
        byte[] rellena = FicherosPrueba.xlsx(List.of(new ArrayList<>(encabezado), fila));
        assertThat(estado(importar(gestorA, rellena, huellaValida(gestorA, rellena, 1, 0)))).isEqualTo(200);
    }

    @Test
    void laExportacionRespetaFiltrosEnmascaraLaCuentaYQuedaAuditada() throws Exception {
        byte[] fichero = FicherosPrueba.xlsx(List.of(ENCABEZADO,
                List.of(1, "Ana", "Ruiz", "12345678Z", "", IBAN, "", "", "", ""),
                List.of(2, "Luis", "Pérez", "", "", "", 1, "", "", "")));
        importar(gestorA, fichero, huellaValida(gestorA, fichero, 2, 0));
        assertThat(estado(gestorA.hacerConCsrf(post("/api/censo/hermanos/" + idDeNumero(entidadA, 2) + "/baja")
                .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\": \"VOLUNTARIA\"}")))).isEqualTo(200);

        Navegador lector = personaCon(entidadA, "CENSO:VER");
        MvcResult todos = lector.hacer(get(EXPORTAR));
        assertThat(estado(todos)).isEqualTo(200);
        assertThat(todos.getResponse().getContentType()).contains("spreadsheetml");
        List<List<String>> filas = leer(todos);
        assertThat(filas).hasSize(3);
        assertThat(filas.getFirst()).contains("Número", "DNI/NIE", "IBAN (últimas cifras)", "Pagador");
        int iban = filas.getFirst().indexOf("IBAN (últimas cifras)");
        assertThat(filas.get(1).get(iban)).isEqualTo("**** 1332");
        assertThat(filas.toString()).doesNotContain(IBAN);
        int pagador = filas.getFirst().indexOf("Pagador");
        assertThat(filas.get(2).get(pagador)).isEqualTo("Ana Ruiz");

        List<List<String>> activos = leer(lector.hacer(get(EXPORTAR).param("estado", "ACTIVO")));
        assertThat(activos).hasSize(2);
        assertThat(jdbc.queryForObject("""
                SELECT detalle ->> 'filas' FROM auditoria WHERE accion = 'censo.exportar' AND entidad_id = ?
                 ORDER BY instante DESC LIMIT 1""", String.class, entidadA)).isEqualTo("1");
        assertThat(jdbc.queryForObject("""
                SELECT detalle ->> 'estado' FROM auditoria WHERE accion = 'censo.exportar' AND entidad_id = ?
                 ORDER BY instante DESC LIMIT 1""", String.class, entidadA)).isEqualTo("ACTIVO");
    }

    // --- Autorización y acceso cruzado -----------------------------------------------------------

    @Test
    void conPermisoDeVerSoloSeExporta() throws Exception {
        Navegador lector = personaCon(entidadA, "CENSO:VER");
        byte[] fichero = FicherosPrueba.csv("Nombre;Primer apellido\nAna;Ruiz\n");
        assertThat(estado(lector.hacer(get(EXPORTAR)))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(PLANTILLA)))).isEqualTo(403);
        assertThat(estado(validar(lector, fichero))).isEqualTo(403);
        assertThat(estado(importar(lector, fichero, ImportacionService.huella(fichero)))).isEqualTo(403);
        Navegador sinCenso = personaCon(entidadA, "TABLON:VER");
        assertThat(estado(sinCenso.hacer(get(EXPORTAR)))).isEqualTo(403);
        assertThat(hermanosDe(entidadA)).isZero();
    }

    @Test
    void elCensoDeOtraEntidadNoCuentaAlImportarNiSaleAlExportar() throws Exception {
        // B tiene al hermano 1, con DNI, cuenta y un mandato; y al 5.
        byte[] deB = FicherosPrueba.xlsx(List.of(ENCABEZADO,
                List.of(1, "Bea", "Sanz", "12345678Z", "", IBAN, "", "REF-B", "01/01/2020", ""),
                List.of(5, "Blas", "Sanz", "", "", "", "", "", "", "")));
        importar(gestorB, deB, huellaValida(gestorB, deB, 2, 0));

        // A importa filas con los mismos número, DNI y referencia: en A son nuevas y válidas.
        byte[] deA = FicherosPrueba.xlsx(List.of(ENCABEZADO,
                List.of(1, "Ana", "Ruiz", "12345678Z", "", IBAN, "", "REF-B", "01/01/2021", ""),
                List.of(2, "Luis", "Pérez", "", "", "", 5, "", "", "")));
        MvcResult validacion = validar(gestorA, deA);
        String informe = cuerpo(validacion);
        assertThat((Integer) JsonPath.read(informe, "$.omitidas")).isZero();
        // El 5 de B no existe para A.
        assertThat((List<String>) JsonPath.read(informe, "$.errores[*].codigo")).containsExactly("pagador_desconocido");

        byte[] corregido = FicherosPrueba.xlsx(List.of(ENCABEZADO,
                List.of(1, "Ana", "Ruiz", "12345678Z", "", IBAN, "", "REF-B", "01/01/2021", ""),
                List.of(2, "Luis", "Pérez", "", "", "", 1, "", "", "")));
        assertThat(estado(importar(gestorA, corregido, huellaValida(gestorA, corregido, 2, 0)))).isEqualTo(200);
        assertThat(jdbc.queryForObject("""
                SELECT p.entidad_id FROM hermano h JOIN hermano p ON p.id = h.pagador_id
                 WHERE h.entidad_id = ? AND h.numero = 2""", UUID.class, entidadA)).isEqualTo(entidadA);
        assertThat(jdbc.queryForObject("SELECT nombre FROM hermano WHERE entidad_id = ? AND numero = 1", String.class,
                entidadB)).isEqualTo("Bea");
        assertThat(hermanosDe(entidadB)).isEqualTo(2);

        String exportadoA = leer(gestorA.hacer(get(EXPORTAR))).toString();
        assertThat(exportadoA).contains("Ana", "Luis").doesNotContain("Bea", "Blas");
    }

    @Test
    void validarDemasiadasVecesSeguidasSeLimita() throws Exception {
        byte[] fichero = FicherosPrueba.csv("Nombre;Primer apellido\nAna;Ruiz\n");
        for (int i = 0; i < ImportacionService.VALIDACIONES_POR_MINUTO; i++) {
            assertThat(estado(validar(gestorA, fichero))).isEqualTo(200);
        }
        MvcResult limitada = validar(gestorA, fichero);
        assertThat(estado(limitada)).isEqualTo(429);
        assertThat(error(limitada)).isEqualTo("demasiadas_peticiones");
    }

    @Test
    void unFicheroQueNoEsUnaHojaDeCalculoSeRechaza() throws Exception {
        byte[] ejecutable = {'M', 'Z', 0, 0, 3, 0, 0, 0, 4, 0};
        MvcResult resultado = gestorA.hacerConCsrf(multipart(VALIDAR)
                .file(new MockMultipartFile("fichero", "censo.xlsx", "application/vnd.ms-excel", ejecutable)));
        assertThat(estado(resultado)).isEqualTo(400);
        assertThat(error(resultado)).isEqualTo("fichero_no_valido");
    }

    // --- Utilidades ------------------------------------------------------------------------------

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

    private static MvcResult validar(Navegador navegador, byte[] fichero) throws Exception {
        return navegador.hacerConCsrf(multipart(VALIDAR).file(new MockMultipartFile("fichero", "censo.xlsx",
                MediaType.APPLICATION_OCTET_STREAM_VALUE, fichero)));
    }

    private static MvcResult importar(Navegador navegador, byte[] fichero, String huella) throws Exception {
        return navegador.hacerConCsrf(multipart(IMPORTAR).file(new MockMultipartFile("fichero", "censo.xlsx",
                MediaType.APPLICATION_OCTET_STREAM_VALUE, fichero)).param("huella", huella));
    }

    /** Valida, comprueba el resumen y devuelve la huella para importar. */
    private static String huellaValida(Navegador navegador, byte[] fichero, int nuevas, int omitidas) throws Exception {
        MvcResult resultado = validar(navegador, fichero);
        String informe = cuerpo(resultado);
        assertThat(estado(resultado)).as(informe).isEqualTo(200);
        assertThat((Integer) JsonPath.read(informe, "$.conErrores")).as(informe).isZero();
        assertThat((Integer) JsonPath.read(informe, "$.nuevas")).isEqualTo(nuevas);
        assertThat((Integer) JsonPath.read(informe, "$.omitidas")).isEqualTo(omitidas);
        return JsonPath.read(informe, "$.huella");
    }

    private static List<List<String>> leer(MvcResult resultado) throws Exception {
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

    private long hermanosDe(UUID entidad) {
        return jdbc.queryForObject("SELECT count(*) FROM hermano WHERE entidad_id = ?", Long.class, entidad);
    }

    private UUID idDeNumero(UUID entidad, int numero) {
        return jdbc.queryForObject("SELECT id FROM hermano WHERE entidad_id = ? AND numero = ?", UUID.class, entidad,
                numero);
    }

    private static int estado(MvcResult resultado) {
        return resultado.getResponse().getStatus();
    }

    private static String cuerpo(MvcResult resultado) throws Exception {
        return resultado.getResponse().getContentAsString();
    }

    private static String error(MvcResult resultado) throws Exception {
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.error");
    }
}
