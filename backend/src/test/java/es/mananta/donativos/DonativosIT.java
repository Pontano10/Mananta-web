package es.mananta.donativos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.ServidorOidcSimulado.Persona;

/** Donantes, donativos, apuntes en el libro y certificado anual: permisos, módulo apagado y acceso cruzado (S41). */
class DonativosIT extends PruebaAccesoCruzado {

    private static final String BASE = "/api/donativos";
    // Se calculan en cada prueba (no al cargar la clase): una suite que cruza la medianoche no falla por ello.
    private LocalDate HOY;
    private int ANIO;

    @org.springframework.beans.factory.annotation.Autowired
    private DonantesService donantesService;

    private Navegador tesorero;
    private Navegador tesoreroB;
    private String cifA;

    @BeforeEach
    void preparar() throws Exception {
        HOY = LocalDate.now(ZoneId.of("Europe/Madrid"));
        ANIO = HOY.getYear();
        AUTH.olvidarFallos();
        activar(entidadA);
        activar(entidadB);
        // El CIF de una entidad es único en toda la base (que no se vacía entre pruebas).
        cifA = cifAleatorio();
        jdbc.update("UPDATE entidad SET cif = ?, direccion = 'Calle Aguilar 1', codigo_postal = '14500', "
                + "localidad = 'Puente Genil' WHERE id = ?", cifA, entidadA);
        jdbc.update("UPDATE entidad SET cif = ? WHERE id = ?", cifAleatorio(), entidadB);
        tesorero = personaCon(entidadA, "DONATIVOS:EDITAR", "CENSO:EDITAR");
        tesoreroB = personaCon(entidadB, "DONATIVOS:EDITAR", "CENSO:EDITAR");
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void donantesDonativosLibroYCertificado() throws Exception {
        String empresa = crear(tesorero, BASE + "/donantes", juridica("Flores del Genil SL", "A58000001"));
        String hermano = crear(tesorero, "/api/censo/hermanos", """
                {"nombre": "Ana", "apellido1": "Pérez", "apellido2": "Ruiz", "dni": "12345678Z",
                 "direccion": "Calle Don Gonzalo 3", "codigoPostal": "14500", "localidad": "Puente Genil"}""");
        String ana = crear(tesorero, BASE + "/donantes/desde-hermano/" + hermano, "");
        String detalle = cuerpo(tesorero.hacer(get(BASE + "/donantes/" + ana)));
        assertThat((String) JsonPath.read(detalle, "$.nif")).isEqualTo("12345678Z");
        assertThat((String) JsonPath.read(detalle, "$.nombreCompleto")).isEqualTo("Ana Pérez Ruiz");
        assertThat((String) JsonPath.read(detalle, "$.domicilio")).isEqualTo("Calle Don Gonzalo 3");
        assertThat((String) JsonPath.read(detalle, "$.hermanoId")).isEqualTo(hermano);
        // En la lista, el NIF va enmascarado y sin domicilio.
        String lista = cuerpo(tesorero.hacer(get(BASE + "/donantes")));
        assertThat(JsonPath.<List<String>>read(lista, "$.elementos[*].nif")).containsExactlyInAnyOrder("*****0001", "*****678Z");
        assertThat(lista).doesNotContain("Don Gonzalo");
        // Las columnas cifradas no guardan el NIF en claro.
        assertThat(jdbc.queryForObject("SELECT nif_cifrado FROM donante WHERE id = ?", String.class, UUID.fromString(ana)))
                .doesNotContain("12345678Z");

        String efectivo = crear(tesorero, BASE + "/donativos", dinerario(ana, "50.00", "EFECTIVO", false));
        crear(tesorero, BASE + "/donativos", dinerario(ana, "100", "TRANSFERENCIA", false));
        crear(tesorero, BASE + "/donativos", """
                {"donanteId": "%s", "fecha": "%s", "tipo": "ESPECIE", "importe": "300",
                 "descripcion": "Juego de candelabros de plata", "documento": "Acta de entrega n.º 4"}"""
                .formatted(empresa, HOY));
        assertThat(libro()).containsExactlyInAnyOrder("Caja:DONATIVO:50.00", "Banco:DONATIVO:100.00");
        assertThat(jdbc.queryForObject("""
                SELECT DISTINCT c.sistema FROM movimiento m JOIN categoria_movimiento c ON c.id = m.categoria_id
                 WHERE m.entidad_id = ? AND m.origen = 'DONATIVO'""", String.class, entidadA)).isEqualTo("DONATIVOS");

        MvcResult anular = tesorero.hacerConCsrf(json(post(BASE + "/donativos/" + efectivo + "/anular"),
                "{\"motivo\": \"Registrado dos veces\"}"));
        assertThat(estado(anular)).as(cuerpo(anular)).isEqualTo(200);
        assertThat((String) JsonPath.read(cuerpo(anular), "$.estado")).isEqualTo("ANULADO");
        assertThat(libro()).containsExactlyInAnyOrder("Caja:DONATIVO:50.00", "Caja:RECTIFICACION:-50.00",
                "Banco:DONATIVO:100.00");
        assertThat(error(tesorero.hacerConCsrf(json(post(BASE + "/donativos/" + efectivo + "/anular"),
                "{\"motivo\": \"Otra vez\"}")))).isEqualTo("donativo_anulado");
        assertThat(libro()).hasSize(3);

        String pagina = cuerpo(tesorero.hacer(get(BASE + "/donativos").param("anio", String.valueOf(ANIO))));
        assertThat((Integer) JsonPath.read(pagina, "$.total")).isEqualTo(3);
        assertThat(JsonPath.<Double>read(pagina, "$.importeVigente")).isEqualTo(400.0);

        // Sin configurar, no hay certificados.
        assertThat(error(tesorero.hacer(get(certificado(ana))))).isEqualTo("configuracion_incompleta");
        configurar(tesorero, "IGLESIA_CATOLICA", 0);

        String resumen = cuerpo(tesorero.hacer(get(BASE + "/certificados").param("anio", String.valueOf(ANIO))));
        assertThat((Boolean) JsonPath.read(resumen, "$.configurada")).isTrue();
        assertThat(JsonPath.<List<String>>read(resumen, "$.donantes[*].nombre"))
                .containsExactly("Ana Pérez Ruiz", "Flores del Genil SL");
        assertThat(JsonPath.<List<Double>>read(resumen, "$.donantes[*].total")).containsExactly(100.0, 300.0);

        MvcResult pdf = tesorero.hacer(get(certificado(ana)));
        assertThat(pdf.getResponse().getContentType()).isEqualTo(MediaType.APPLICATION_PDF_VALUE);
        String texto = texto(pdf.getResponse().getContentAsByteArray());
        assertThat(texto).contains("Certificado de donativos " + ANIO).contains("12345678Z").contains("Ana Pérez Ruiz")
                .contains(cifA).contains("artículo 16 de la Ley 49/2002").contains("irrevocable")
                .contains("100,00 €").contains("transferencia").doesNotContain("50,00");
        String especie = texto(tesorero.hacer(get(certificado(empresa))).getResponse().getContentAsByteArray());
        assertThat(especie).contains("candelabros").contains("Acta de entrega").contains("300,00 €");

        MvcResult zip = tesorero.hacer(get(BASE + "/certificados/" + ANIO + "/zip"));
        assertThat(estado(zip)).isEqualTo(200);
        assertThat(entradas(zip.getResponse().getContentAsByteArray())).containsExactly(
                "donativos-" + ANIO + "-ana-perez-ruiz.pdf", "donativos-" + ANIO + "-flores-del-genil-sl.pdf");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE entidad_id = ? AND accion LIKE 'donativos.certificado%'",
                Long.class, entidadA)).isEqualTo(3L);
        // La auditoría no guarda NIF ni domicilio.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE entidad_id = ? AND (detalle::text LIKE '%12345678Z%'"
                + " OR detalle::text LIKE '%Gonzalo%')", Long.class, entidadA)).isZero();
    }

    @Test
    void sinAcogidaSaleUnJustificanteSinMencionFiscal() throws Exception {
        String donante = crear(tesorero, BASE + "/donantes", fisica("Luis", "Gómez", "87654321X"));
        crear(tesorero, BASE + "/donativos", dinerario(donante, "20", "EFECTIVO", false));
        configurar(tesorero, "NO_ACOGIDA", 0);
        String texto = texto(tesorero.hacer(get(certificado(donante))).getResponse().getContentAsByteArray());
        assertThat(texto).contains("Justificante de donativos").contains("no sirve para aplicar la deducción")
                .doesNotContain("irrevocable").doesNotContain("Certificado de donativos");
        // Cambiar la configuración exige la versión vigente.
        assertThat(error(tesorero.hacerConCsrf(json(put(BASE + "/configuracion"), configuracion("LEY_49_2002", 5)))))
                .isEqualTo("conflicto");
        configurar(tesorero, "LEY_49_2002", 0);
        texto = texto(tesorero.hacer(get(certificado(donante))).getResponse().getContentAsByteArray());
        assertThat(texto).contains("régimen fiscal especial").contains("irrevocable");
        // Sin CIF de la entidad no hay certificado.
        jdbc.update("UPDATE entidad SET cif = NULL WHERE id = ?", entidadA);
        assertThat(error(tesorero.hacer(get(certificado(donante))))).isEqualTo("configuracion_incompleta");
    }

    @Test
    void yaEnElLibroNoApuntaYUnEspecieTampoco() throws Exception {
        String donante = crear(tesorero, BASE + "/donantes", fisica("Luis", "Gómez", "87654321X"));
        String id = crear(tesorero, BASE + "/donativos", dinerario(donante, "20", "EFECTIVO", true));
        assertThat(libro()).isEmpty();
        assertThat(estado(tesorero.hacerConCsrf(json(post(BASE + "/donativos/" + id + "/anular"), "{\"motivo\": \"Error\"}"))))
                .isEqualTo(200);
        assertThat(libro()).isEmpty();
    }

    @Test
    void laCategoriaDonativosDeAntesPasaASerLaDeSistema() throws Exception {
        // Una entidad con las categorías de S33, cuando «Donativos» aún no era de sistema.
        Navegador tesoreria = personaCon(entidadA, "TESORERIA:EDITAR");
        assertThat(estado(tesoreria.hacer(get("/api/tesoreria/categorias-movimiento")))).isEqualTo(200);
        UUID categoria = jdbc.queryForObject("SELECT id FROM categoria_movimiento WHERE entidad_id = ? AND sistema = 'DONATIVOS'",
                UUID.class, entidadA);
        jdbc.update("UPDATE categoria_movimiento SET sistema = NULL WHERE id = ?", categoria);
        String donante = crear(tesorero, BASE + "/donantes", fisica("Luis", "Gómez", "87654321X"));
        crear(tesorero, BASE + "/donativos", dinerario(donante, "20", "EFECTIVO", false));
        assertThat(jdbc.queryForObject("SELECT categoria_id FROM movimiento WHERE entidad_id = ? AND origen = 'DONATIVO'",
                UUID.class, entidadA)).isEqualTo(categoria);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM categoria_movimiento WHERE entidad_id = ? AND lower(nombre) = 'donativos'",
                Long.class, entidadA)).isEqualTo(1L);
    }

    @Test
    void conElModuloApagadoLaApiNoExisteAunqueHayaPermiso() throws Exception {
        jdbc.update("DELETE FROM entidad_modulo WHERE entidad_id = ? AND modulo = 'DONATIVOS'", entidadA);
        assertThat(estado(tesorero.hacer(get(BASE + "/donantes")))).isEqualTo(404);
        assertThat(estado(tesorero.hacerConCsrf(json(post(BASE + "/donantes"), fisica("Luis", "Gómez", "87654321X")))))
                .isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM donante WHERE entidad_id = ?", Long.class, entidadA)).isZero();
    }

    // --- Autorización ----------------------------------------------------------------------------

    @Test
    void conVerSeLeeConNifEnmascaradoPeroNiSeDescargaNiSeEscribe() throws Exception {
        String donante = crear(tesorero, BASE + "/donantes", """
                {"naturaleza": "FISICA", "nombre": "Luis", "apellido1": "Gómez", "nif": "87654321X",
                 "domicilio": "Calle Ancha 5", "codigoPostal": "14500", "localidad": "Puente Genil"}""");
        String donativo = crear(tesorero, BASE + "/donativos", dinerario(donante, "20", "EFECTIVO", false));
        configurar(tesorero, "IGLESIA_CATOLICA", 0);
        Navegador lector = personaCon(entidadA, "DONATIVOS:VER");
        assertThat(estado(lector.hacer(get(BASE + "/donantes")))).isEqualTo(200);
        // E10: con VER, la ficha va con el NIF enmascarado y sin domicilio; los certificados exigen EDITAR.
        String ficha = cuerpo(lector.hacer(get(BASE + "/donantes/" + donante)));
        assertThat((String) JsonPath.read(ficha, "$.nif")).isEqualTo("*****321X");
        assertThat(ficha).doesNotContain("Ancha").doesNotContain("14500").contains("Puente Genil");
        assertThat(estado(lector.hacer(get(BASE + "/donativos")))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(BASE + "/configuracion")))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(BASE + "/certificados")))).isEqualTo(200);
        assertThat(estado(lector.hacer(get(certificado(donante))))).isEqualTo(403);
        assertThat(estado(lector.hacer(get(BASE + "/certificados/" + ANIO + "/zip")))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(post(BASE + "/donantes"), fisica("Eva", "Ruiz", "11111111H")))))
                .isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(post(BASE + "/donativos"), dinerario(donante, "5", "EFECTIVO", false)))))
                .isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(post(BASE + "/donativos/" + donativo + "/anular"), "{\"motivo\": \"x\"}"))))
                .isEqualTo(403);
        assertThat(estado(lector.hacer(get(BASE + "/hermanos")))).isEqualTo(403);
        assertThat(estado(lector.hacerConCsrf(json(put(BASE + "/configuracion"), configuracion("NO_ACOGIDA", 1)))))
                .isEqualTo(403);

        Navegador ajeno = personaCon(entidadA, "TESORERIA:EDITAR");
        assertThat(estado(ajeno.hacer(get(BASE + "/donantes")))).isEqualTo(403);
        assertThat(estado(ajeno.hacer(get(certificado(donante))))).isEqualTo(403);
    }

    // --- Acceso cruzado --------------------------------------------------------------------------

    @Test
    void bNoTocaNadaDeA() throws Exception {
        String hermano = crear(tesorero, "/api/censo/hermanos", """
                {"nombre": "Ana", "apellido1": "Pérez", "dni": "12345678Z"}""");
        String donante = crear(tesorero, BASE + "/donantes", fisica("Luis", "Gómez", "87654321X"));
        String donativo = crear(tesorero, BASE + "/donativos", dinerario(donante, "20", "EFECTIVO", false));
        configurar(tesorero, "IGLESIA_CATOLICA", 0);
        configurar(tesoreroB, "IGLESIA_CATOLICA", 0);

        assertThat(estado(tesoreroB.hacer(get(BASE + "/donantes/" + donante)))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(json(put(BASE + "/donantes/" + donante),
                conVersion(fisica("Luis", "Gómez", "87654321X"), 0))))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(post(BASE + "/donantes/" + donante + "/archivar")))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(delete(BASE + "/donantes/" + donante)))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(json(post(BASE + "/donativos/" + donativo + "/anular"),
                "{\"motivo\": \"x\"}")))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacer(get(certificado(donante))))).isEqualTo(404);
        assertThat(estado(tesoreroB.hacerConCsrf(post(BASE + "/donantes/desde-hermano/" + hermano)))).isEqualTo(404);
        assertThat(campo(tesoreroB.hacerConCsrf(json(post(BASE + "/donativos"), dinerario(donante, "5", "EFECTIVO", false)))))
                .isEqualTo("donanteId");
        String listaB = cuerpo(tesoreroB.hacer(get(BASE + "/donativos").param("donante", donante)));
        assertThat((Integer) JsonPath.read(listaB, "$.total")).isZero();
        assertThat(cuerpo(tesoreroB.hacer(get(BASE + "/donantes")))).doesNotContain(donante);
        assertThat(cuerpo(tesoreroB.hacer(get(BASE + "/certificados")))).doesNotContain(donante);
        // B puede tener un donante con el mismo NIF.
        crear(tesoreroB, BASE + "/donantes", fisica("Luis", "Gómez", "87654321X"));
        assertThat(jdbc.queryForObject("SELECT estado FROM donativo WHERE id = ?", String.class, UUID.fromString(donativo)))
                .isEqualTo("VIGENTE");
    }

    // --- Validaciones ----------------------------------------------------------------------------

    @Test
    void validaDonantesYDonativos() throws Exception {
        assertThat(campo(tesorero.hacerConCsrf(json(post(BASE + "/donantes"), fisica("Luis", "Gómez", "12345678A")))))
                .isEqualTo("nif");
        assertThat(campo(tesorero.hacerConCsrf(json(post(BASE + "/donantes"), fisica("Luis", "", "87654321X")))))
                .isEqualTo("apellido1");
        assertThat(campo(tesorero.hacerConCsrf(json(post(BASE + "/donantes"), """
                {"naturaleza": "JURIDICA", "nombre": "Bar SL", "apellido1": "X", "nif": "A58000001"}"""))))
                .isEqualTo("apellido1");
        assertThat(campo(tesorero.hacerConCsrf(json(post(BASE + "/donantes"), """
                {"naturaleza": "FISICA", "nombre": "Eva", "apellido1": "Ruiz", "nif": "11111111H", "codigoPostal": "1450"}"""))))
                .isEqualTo("codigoPostal");
        String luis = crear(tesorero, BASE + "/donantes", fisica("Luis", "Gómez", "87654321-x"));
        assertThat(error(tesorero.hacerConCsrf(json(post(BASE + "/donantes"), fisica("Otro", "Gómez", "87654321X")))))
                .isEqualTo("nif_repetido");
        assertThat(error(tesorero.hacerConCsrf(json(put(BASE + "/donantes/" + luis),
                conVersion(fisica("Luis", "Gómez", "87654321X"), 7))))).isEqualTo("conflicto");
        assertThat(estado(tesorero.hacerConCsrf(json(put(BASE + "/donantes/" + luis),
                conVersion(fisica("Luis", "Gómez Sánchez", "87654321X"), 0))))).isEqualTo(200);

        // Hermanos: sin DNI no; dos veces tampoco.
        String sinDni = crear(tesorero, "/api/censo/hermanos", "{\"nombre\": \"Pepe\", \"apellido1\": \"Sin\"}");
        assertThat(error(tesorero.hacerConCsrf(post(BASE + "/donantes/desde-hermano/" + sinDni)))).isEqualTo("sin_dni");
        String conDni = crear(tesorero, "/api/censo/hermanos", """
                {"nombre": "Eva", "apellido1": "Ruiz", "dni": "11111111H"}""");
        crear(tesorero, BASE + "/donantes/desde-hermano/" + conDni, "");
        assertThat(error(tesorero.hacerConCsrf(post(BASE + "/donantes/desde-hermano/" + conDni)))).isEqualTo("ya_es_donante");
        assertThat(JsonPath.<List<Object>>read(cuerpo(tesorero.hacer(get(BASE + "/hermanos").param("buscar", "Eva"))), "$"))
                .hasSize(1);

        record Caso(String cuerpo, String campo) {
        }
        for (Caso caso : List.of(
                new Caso(dinerario(luis, "20", null, false), "medio"),
                new Caso(dinerario(luis, "0", "EFECTIVO", false), "importe"),
                new Caso(dinerario(luis, "1.234", "EFECTIVO", false), "importe"),
                new Caso("""
                        {"donanteId": "%s", "fecha": "%s", "tipo": "DINERARIO", "importe": "5", "medio": "EFECTIVO"}"""
                        .formatted(luis, HOY.plusDays(1)), "fecha"),
                new Caso("""
                        {"donanteId": "%s", "fecha": "%s", "tipo": "ESPECIE", "importe": "5"}""".formatted(luis, HOY),
                        "descripcion"),
                new Caso("""
                        {"donanteId": "%s", "fecha": "%s", "tipo": "ESPECIE", "importe": "5", "medio": "EFECTIVO",
                         "descripcion": "Libro"}""".formatted(luis, HOY), "medio"),
                new Caso(dinerario(UUID.randomUUID().toString(), "5", "EFECTIVO", false), "donanteId"))) {
            MvcResult resultado = tesorero.hacerConCsrf(json(post(BASE + "/donativos"), caso.cuerpo()));
            assertThat(estado(resultado)).as(caso.cuerpo()).isEqualTo(422);
            assertThat(campo(resultado)).as(caso.cuerpo()).isEqualTo(caso.campo());
        }

        // Un donante archivado no recibe donativos; uno con donativos no se borra.
        crear(tesorero, BASE + "/donativos", dinerario(luis, "5", "EFECTIVO", false));
        assertThat(error(tesorero.hacerConCsrf(delete(BASE + "/donantes/" + luis)))).isEqualTo("en_uso");
        assertThat(estado(tesorero.hacerConCsrf(post(BASE + "/donantes/" + luis + "/archivar")))).isEqualTo(200);
        assertThat(campo(tesorero.hacerConCsrf(json(post(BASE + "/donativos"), dinerario(luis, "5", "EFECTIVO", false)))))
                .isEqualTo("donanteId");
        String sinUso = crear(tesorero, BASE + "/donantes", juridica("Bar SL", "A58000001"));
        assertThat(estado(tesorero.hacerConCsrf(delete(BASE + "/donantes/" + sinUso)))).isEqualTo(204);
    }

    @Test
    void unEjercicioCerradoNoAdmiteDonativosEnElLibro() throws Exception {
        String donante = crear(tesorero, BASE + "/donantes", fisica("Luis", "Gómez", "87654321X"));
        int anterior = ANIO - 1;
        jdbc.update("""
                INSERT INTO ejercicio_contable (entidad_id, ejercicio, inicio, fin, estado, cerrado, ingresos, gastos)
                VALUES (?, ?, ?, ?, 'CERRADO', now(), 0, 0)""", entidadA, anterior, LocalDate.of(anterior, 1, 1),
                LocalDate.of(anterior, 12, 31));
        String cuerpo = """
                {"donanteId": "%s", "fecha": "%s", "tipo": "DINERARIO", "importe": "5", "medio": "EFECTIVO"}"""
                .formatted(donante, LocalDate.of(anterior, 6, 1));
        assertThat(error(tesorero.hacerConCsrf(json(post(BASE + "/donativos"), cuerpo)))).isEqualTo("ejercicio_cerrado");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM donativo WHERE entidad_id = ?", Long.class, entidadA)).isZero();
        // Marcado como ya apuntado, sí se registra (no toca el libro).
        String yaApuntado = cuerpo.replace("\"medio\"", "\"yaEnLibro\": true, \"medio\"");
        assertThat(estado(tesorero.hacerConCsrf(json(post(BASE + "/donativos"), yaApuntado)))).isEqualTo(201);
    }

    // --- Estabilización E10 ------------------------------------------------------------------------

    @Test
    void sinPermisoDeCensoNoSeCopianDatosDelCenso() throws Exception {
        String hermano = crear(tesorero, "/api/censo/hermanos", """
                {"nombre": "Ana", "apellido1": "Pérez", "dni": "12345678Z", "direccion": "Calle Don Gonzalo 3"}""");
        Navegador soloDonativos = personaCon(entidadA, "DONATIVOS:EDITAR");
        assertThat(estado(soloDonativos.hacer(get(BASE + "/hermanos").param("buscar", "Ana")))).isEqualTo(403);
        assertThat(estado(soloDonativos.hacerConCsrf(post(BASE + "/donantes/desde-hermano/" + hermano)))).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM donante WHERE entidad_id = ?", Long.class, entidadA)).isZero();
        // Con Censo:VER, sí.
        Navegador conCenso = personaCon(entidadA, "DONATIVOS:EDITAR", "CENSO:VER");
        assertThat(estado(conCenso.hacer(get(BASE + "/hermanos").param("buscar", "Ana")))).isEqualTo(200);
        crear(conCenso, BASE + "/donantes/desde-hermano/" + hermano, "");
    }

    @Test
    void elCodigoPostalDelDonanteSeGuardaCifradoConSuProvincia() throws Exception {
        String donante = crear(tesorero, BASE + "/donantes", """
                {"naturaleza": "FISICA", "nombre": "Eva", "apellido1": "Ruiz", "nif": "11111111H", "codigoPostal": "14500"}""");
        var fila = jdbc.queryForMap("SELECT codigo_postal, codigo_postal_cifrado, provincia FROM donante WHERE id = ?",
                UUID.fromString(donante));
        assertThat(fila.get("codigo_postal")).isNull();
        assertThat((String) fila.get("codigo_postal_cifrado")).isNotBlank().doesNotContain("14500");
        assertThat(fila.get("provincia")).isEqualTo("14");
        assertThat((String) JsonPath.read(cuerpo(tesorero.hacer(get(BASE + "/donantes/" + donante))), "$.codigoPostal"))
                .isEqualTo("14500");

        // Un donante guardado antes de V40 (código postal en claro) se cifra al arrancar.
        jdbc.update("UPDATE donante SET codigo_postal = '41001', codigo_postal_cifrado = NULL, provincia = '41' WHERE id = ?",
                UUID.fromString(donante));
        donantesService.cifrarCodigosPostalesAntiguos();
        fila = jdbc.queryForMap("SELECT codigo_postal, codigo_postal_cifrado FROM donante WHERE id = ?",
                UUID.fromString(donante));
        assertThat(fila.get("codigo_postal")).isNull();
        assertThat((String) fila.get("codigo_postal_cifrado")).doesNotContain("41001");
        assertThat((String) JsonPath.read(cuerpo(tesorero.hacer(get(BASE + "/donantes/" + donante))), "$.codigoPostal"))
                .isEqualTo("41001");
    }

    @Test
    void unDobleEnvioNoRegistraDosDonativos() throws Exception {
        String donante = crear(tesorero, BASE + "/donantes", fisica("Luis", "Gómez", "87654321X"));
        crear(tesorero, BASE + "/donativos", dinerario(donante, "20", "EFECTIVO", false));
        assertThat(error(tesorero.hacerConCsrf(json(post(BASE + "/donativos"), dinerario(donante, "20", "EFECTIVO", false)))))
                .isEqualTo("donativo_duplicado");
        assertThat(libro()).containsExactly("Caja:DONATIVO:20.00");
        // Otro importe sí; y pasado el plazo, el mismo también.
        crear(tesorero, BASE + "/donativos", dinerario(donante, "25", "EFECTIVO", false));
        jdbc.update("UPDATE donativo SET creado = now() - interval '1 minute' WHERE entidad_id = ?", entidadA);
        crear(tesorero, BASE + "/donativos", dinerario(donante, "20", "EFECTIVO", false));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM donativo WHERE entidad_id = ?", Long.class, entidadA))
                .isEqualTo(3L);
    }

    @Test
    void unAnioYaDeclaradoPideConfirmarAlRegistrarYAlAnular() throws Exception {
        String donante = crear(tesorero, BASE + "/donantes", fisica("Luis", "Gómez", "87654321X"));
        String donativo = crear(tesorero, BASE + "/donativos", dinerario(donante, "20", "EFECTIVO", true));
        jdbc.update("""
                INSERT INTO modelo182_generacion (id, entidad_id, anio, justificante, tipo, registros, importe, sha256,
                       generado_por)
                SELECT ?, ?, ?, ?, 'ORDINARIA', 1, 20, repeat('a', 64), creado_por FROM donativo WHERE id = ?""",
                UUID.randomUUID(), entidadA, ANIO, "182" + ANIO + "000001", UUID.fromString(donativo));

        String otro = dinerario(donante, "30", "EFECTIVO", true);
        assertThat(error(tesorero.hacerConCsrf(json(post(BASE + "/donativos"), otro)))).isEqualTo("anio_declarado");
        assertThat(error(tesorero.hacerConCsrf(json(post(BASE + "/donativos/" + donativo + "/anular"),
                "{\"motivo\": \"Error\"}")))).isEqualTo("anio_declarado");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM donativo WHERE entidad_id = ? AND estado = 'VIGENTE'",
                Long.class, entidadA)).isEqualTo(1L);

        crear(tesorero, BASE + "/donativos", otro.replace("}", ", \"confirmarDeclarado\": true}"));
        MvcResult anular = tesorero.hacerConCsrf(json(post(BASE + "/donativos/" + donativo + "/anular"),
                "{\"motivo\": \"Error\", \"confirmarDeclarado\": true}"));
        assertThat(estado(anular)).as(cuerpo(anular)).isEqualTo(200);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM auditoria WHERE entidad_id = ? AND accion IN ('donativo.registrar', 'donativo.anular')
                   AND detalle::text LIKE '%anio_declarado%'""", Long.class, entidadA)).isEqualTo(2L);
        // Un año sin 182 generado no pide nada.
        crear(tesorero, BASE + "/donativos", """
                {"donanteId": "%s", "fecha": "%s", "tipo": "DINERARIO", "importe": "5", "medio": "EFECTIVO",
                 "yaEnLibro": true}""".formatted(donante, LocalDate.of(ANIO - 1, 12, 31)));
    }

    @Test
    void anularConElEjercicioDeHoyCerradoNoTocaNada() throws Exception {
        String donante = crear(tesorero, BASE + "/donantes", fisica("Luis", "Gómez", "87654321X"));
        String donativo = crear(tesorero, BASE + "/donativos", dinerario(donante, "20", "EFECTIVO", false));
        jdbc.update("UPDATE ejercicio_contable SET estado = 'CERRADO', cerrado = now(), ingresos = 0, gastos = 0 WHERE entidad_id = ? AND ejercicio = ?",
                entidadA, ANIO);
        MvcResult anular = tesorero.hacerConCsrf(json(post(BASE + "/donativos/" + donativo + "/anular"),
                "{\"motivo\": \"Error\"}"));
        assertThat(estado(anular)).as(cuerpo(anular)).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT estado FROM donativo WHERE id = ?", String.class, UUID.fromString(donativo)))
                .isEqualTo("VIGENTE");
        assertThat(libro()).containsExactly("Caja:DONATIVO:20.00");
    }

    @Test
    void dosAnulacionesALaVezDejanUnaSolaRectificacion() throws Exception {
        String donante = crear(tesorero, BASE + "/donantes", fisica("Luis", "Gómez", "87654321X"));
        String donativo = crear(tesorero, BASE + "/donativos", dinerario(donante, "20", "EFECTIVO", false));
        Navegador otro = personaCon(entidadA, "DONATIVOS:EDITAR");
        var hilos = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var arranque = new java.util.concurrent.CountDownLatch(1);
            List<java.util.concurrent.Future<Integer>> resultados = new ArrayList<>();
            for (Navegador quien : List.of(tesorero, otro)) {
                resultados.add(hilos.submit(() -> {
                    arranque.await();
                    return estado(quien.hacerConCsrf(json(post(BASE + "/donativos/" + donativo + "/anular"),
                            "{\"motivo\": \"Duplicado\"}")));
                }));
            }
            arranque.countDown();
            List<Integer> estados = new ArrayList<>();
            for (var r : resultados) {
                estados.add(r.get());
            }
            assertThat(estados).containsExactlyInAnyOrder(200, 409);
        } finally {
            hilos.shutdownNow();
        }
        assertThat(libro()).containsExactlyInAnyOrder("Caja:DONATIVO:20.00", "Caja:RECTIFICACION:-20.00");
    }

    @Test
    void elCertificadoDeUnAnioNoIncluyeElUnoDeEnero() throws Exception {
        String donante = crear(tesorero, BASE + "/donantes", fisica("Luis", "Gómez", "87654321X"));
        int anterior = ANIO - 1;
        for (LocalDate fecha : List.of(LocalDate.of(anterior, 12, 31), LocalDate.of(ANIO, 1, 1))) {
            crear(tesorero, BASE + "/donativos", """
                    {"donanteId": "%s", "fecha": "%s", "tipo": "DINERARIO", "importe": "%s", "medio": "EFECTIVO",
                     "yaEnLibro": true}""".formatted(donante, fecha, fecha.getYear() == anterior ? "11" : "22"));
        }
        configurar(tesorero, "IGLESIA_CATOLICA", 0);
        String texto = texto(tesorero.hacer(get(BASE + "/certificados/" + anterior + "/donantes/" + donante))
                .getResponse().getContentAsByteArray());
        assertThat(texto).contains("11,00 €").doesNotContain("22,00");
    }

    @Test
    void bNoBuscaHermanosNiDescargaElZipDeA() throws Exception {
        crear(tesorero, "/api/censo/hermanos", "{\"nombre\": \"Ana\", \"apellido1\": \"Pérez\", \"dni\": \"12345678Z\"}");
        String donante = crear(tesorero, BASE + "/donantes", fisica("Luis", "Gómez", "87654321X"));
        crear(tesorero, BASE + "/donativos", dinerario(donante, "20", "EFECTIVO", true));
        configurar(tesorero, "IGLESIA_CATOLICA", 0);
        configurar(tesoreroB, "IGLESIA_CATOLICA", 0);
        assertThat(JsonPath.<List<Object>>read(cuerpo(tesoreroB.hacer(get(BASE + "/hermanos").param("buscar", "Ana"))), "$"))
                .isEmpty();
        assertThat(estado(tesoreroB.hacer(get(BASE + "/certificados/" + ANIO + "/zip")))).isEqualTo(404);
    }

    // --- Ayudas ----------------------------------------------------------------------------------

    private List<String> libro() {
        return jdbc.queryForList("""
                SELECT c.nombre || ':' || m.origen || ':' || m.importe FROM movimiento m
                  JOIN cuenta_tesoreria c ON c.id = m.cuenta_id WHERE m.entidad_id = ? AND m.donativo_id IS NOT NULL""",
                String.class, entidadA);
    }

    private String certificado(String donante) {
        return BASE + "/certificados/" + ANIO + "/donantes/" + donante;
    }

    private void configurar(Navegador quien, String regimen, long version) throws Exception {
        MvcResult r = quien.hacerConCsrf(json(put(BASE + "/configuracion"), configuracion(regimen, version)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
    }

    private static String configuracion(String regimen, long version) {
        return """
                {"regimen": "%s", "destino": "sus fines propios", "localidadFirma": "Puente Genil",
                 "firmanteNombre": "Juan Secretario", "firmanteCargo": "Secretario", "version": %d}"""
                .formatted(regimen, version);
    }

    private static String fisica(String nombre, String apellido, String nif) {
        return """
                {"naturaleza": "FISICA", "nombre": "%s", "apellido1": "%s", "nif": "%s"}""".formatted(nombre, apellido, nif);
    }

    private static String juridica(String nombre, String nif) {
        return """
                {"naturaleza": "JURIDICA", "nombre": "%s", "nif": "%s"}""".formatted(nombre, nif);
    }

    private String dinerario(String donante, String importe, String medio, boolean yaEnLibro) {
        return """
                {"donanteId": "%s", "fecha": "%s", "tipo": "DINERARIO", "importe": "%s", "medio": %s, "yaEnLibro": %s}"""
                .formatted(donante, HOY, importe, medio == null ? "null" : "\"" + medio + "\"", yaEnLibro);
    }

    private static String conVersion(String cuerpo, long version) {
        return cuerpo.substring(0, cuerpo.lastIndexOf('}')) + ", \"version\": " + version + "}";
    }

    private String crear(Navegador quien, String ruta, String cuerpo) throws Exception {
        MvcResult r = quien.hacerConCsrf(cuerpo.isEmpty() ? post(ruta) : json(post(ruta), cuerpo));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(201);
        return JsonPath.read(cuerpo(r), "$.id");
    }

    private void activar(UUID entidad) {
        jdbc.update("INSERT INTO entidad_modulo (id, entidad_id, modulo, activo) VALUES (?, ?, 'DONATIVOS', true)",
                UUID.randomUUID(), entidad);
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

    /** CIF de asociación (G) con su dígito de control. */
    private static String cifAleatorio() {
        String digitos = String.format("%07d", java.util.concurrent.ThreadLocalRandom.current().nextInt(10_000_000));
        int suma = 0;
        for (int i = 0; i < 7; i++) {
            int d = digitos.charAt(i) - '0';
            suma += i % 2 == 0 ? (d * 2) / 10 + (d * 2) % 10 : d;
        }
        return "G" + digitos + (10 - suma % 10) % 10;
    }

    private static String texto(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(doc).replace('\n', ' ').replace("\r", "").replaceAll("\\s+", " ");
        }
    }

    private static List<String> entradas(byte[] zip) throws Exception {
        List<String> nombres = new ArrayList<>();
        try (ZipInputStream entrada = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = entrada.getNextEntry()) != null) {
                nombres.add(e.getName());
            }
        }
        return nombres;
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
