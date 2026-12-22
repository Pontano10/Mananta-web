package es.mananta.donativos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.nio.charset.StandardCharsets;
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

/** Modelo 182: revisión previa, fichero, historial, permisos, módulo apagado y acceso cruzado (S42). */
class Modelo182IT extends PruebaAccesoCruzado {

    private static final String BASE = "/api/donativos";
    private static final int ANIO = LocalDate.now(ZoneId.of("Europe/Madrid")).getYear() - 1;
    private static final String MODELO = BASE + "/modelo-182";

    private Navegador tesorero;
    private Navegador tesoreroB;
    private String cifA;

    @BeforeEach
    void preparar() throws Exception {
        AUTH.olvidarFallos();
        activar(entidadA);
        activar(entidadB);
        cifA = cifAleatorio();
        jdbc.update("UPDATE entidad SET cif = ?, nombre = 'Cofradía de la Prueba' WHERE id = ?", cifA, entidadA);
        jdbc.update("UPDATE entidad SET cif = ? WHERE id = ?", cifAleatorio(), entidadB);
        tesorero = personaCon(entidadA, "DONATIVOS:EDITAR", "CENSO:EDITAR");
        tesoreroB = personaCon(entidadB, "DONATIVOS:EDITAR", "CENSO:EDITAR");
    }

    // --- Hecho cuando ----------------------------------------------------------------------------

    @Test
    void revisaCorrigeYGeneraElFichero() throws Exception {
        String ana = crear(tesorero, BASE + "/donantes", fisica("Ana", "Pérez", "12345678Z", "14500"));
        String luis = crear(tesorero, BASE + "/donantes", fisica("Luis", "Núñez", "87654321X", null));
        String empresa = crear(tesorero, BASE + "/donantes", """
                {"naturaleza": "JURIDICA", "nombre": "Flores del Genil SL", "nif": "A58000001", "codigoPostal": "41001"}""");
        // Ana dona 100 en cada uno de los tres años (recurrente) y 200 más este año: 300 > 250 → 45 %.
        donativo(ana, ANIO - 2, "100");
        donativo(ana, ANIO - 1, "100");
        donativo(ana, ANIO, "100");
        donativo(ana, ANIO, "200");
        donativo(luis, ANIO, "50");
        String anulado = donativo(luis, ANIO, "999");
        assertThat(estado(tesorero.hacerConCsrf(json(post(BASE + "/donativos/" + anulado + "/anular"),
                "{\"motivo\": \"Error\"}")))).isEqualTo(200);
        crear(tesorero, BASE + "/donativos", """
                {"donanteId": "%s", "fecha": "%s", "tipo": "ESPECIE", "importe": "1000",
                 "descripcion": "Candelabros"}""".formatted(empresa, LocalDate.of(ANIO, 3, 1)));
        donativo(empresa, ANIO, "500");

        // Sin configurar: errores de régimen y contacto, y Luis sin código postal.
        String revision = cuerpo(tesorero.hacer(get(MODELO).param("anio", String.valueOf(ANIO))));
        assertThat((Boolean) JsonPath.read(revision, "$.generable")).isFalse();
        assertThat(JsonPath.<List<String>>read(revision, "$.errores[*].codigo"))
                .containsExactlyInAnyOrder("sin_regimen", "sin_contacto", "sin_codigo_postal");
        assertThat(JsonPath.<List<String>>read(revision, "$.declarados[*].nif"))
                .containsExactly("*****678Z", "*****0001", "*****321X");
        assertThat(revision).doesNotContain("12345678Z");
        assertThat((Integer) JsonPath.read(revision, "$.registros")).isEqualTo(4);
        assertThat(JsonPath.<Double>read(revision, "$.totalDinerario")).isEqualTo(850.0);
        assertThat(JsonPath.<Double>read(revision, "$.totalEspecie")).isEqualTo(1000.0);
        assertThat((String) JsonPath.read(revision, "$.justificantePropuesto")).isEqualTo("182" + ANIO + "000001");
        assertThat(error(generar(tesorero, "182" + ANIO + "000001", "ORDINARIA", null))).isEqualTo("modelo182_con_errores");

        configurar(tesorero, "IGLESIA_CATOLICA", "Pérez Ruiz Ana", "957000000", 0);
        assertThat(estado(tesorero.hacerConCsrf(json(put(BASE + "/donantes/" + luis),
                conVersion(fisica("Luis", "Núñez", "87654321X", "14500"), 0))))).isEqualTo(200);
        revision = cuerpo(tesorero.hacer(get(MODELO).param("anio", String.valueOf(ANIO))));
        assertThat((Boolean) JsonPath.read(revision, "$.generable")).as(revision).isTrue();
        assertThat(JsonPath.<List<Integer>>read(revision, "$.declarados[*].porcentaje")).containsExactly(45, 40, 80);
        assertThat(JsonPath.<List<Boolean>>read(revision, "$.declarados[*].recurrente")).containsExactly(true, false, false);

        MvcResult fichero = generar(tesorero, "182" + ANIO + "000001", "ORDINARIA", null);
        assertThat(estado(fichero)).as(cuerpo(fichero)).isEqualTo(200);
        assertThat(fichero.getResponse().getHeader("Content-Disposition")).contains("modelo182-" + ANIO);
        String texto = new String(fichero.getResponse().getContentAsByteArray(), StandardCharsets.ISO_8859_1);
        String[] lineas = texto.split("\r\n");
        assertThat(lineas).hasSize(5).allSatisfy(l -> assertThat(l).hasSize(250));
        assertThat(lineas[0]).startsWith("1182" + ANIO + cifA).contains("COFRADIA DE LA PRUEBA")
                .contains("957000000PEREZ RUIZ ANA");
        assertThat(lineas[0].substring(135, 159)).isEqualTo("000000004" + "000000000185000");
        assertThat(lineas[1]).startsWith("2182" + ANIO + cifA + "12345678Z").contains("PEREZ ANA");
        assertThat(lineas[1].substring(75, 96)).isEqualTo("14A04500" + "0000000030000");
        assertThat(lineas[1].charAt(131)).isEqualTo('1');
        // La empresa: dinerario y en especie en registros separados, al 40 %.
        assertThat(lineas[2]).contains("FLORES DEL GENIL SL");
        assertThat(lineas[2].substring(75, 97)).isEqualTo("41A04000" + "0000000050000" + " ");
        assertThat(lineas[3].substring(75, 97)).isEqualTo("41A04000" + "0000000100000" + "X");
        assertThat(lineas[4]).contains("NUÑEZ LUIS");
        assertThat(lineas[4].substring(75, 96)).isEqualTo("14A08000" + "0000000005000");

        // Historial con la huella; la auditoría no guarda NIF.
        revision = cuerpo(tesorero.hacer(get(MODELO).param("anio", String.valueOf(ANIO))));
        assertThat(JsonPath.<List<String>>read(revision, "$.historial[*].justificante"))
                .containsExactly("182" + ANIO + "000001");
        assertThat(JsonPath.<List<String>>read(revision, "$.avisos[*].codigo")).contains("ya_generado");
        assertThat((String) JsonPath.read(revision, "$.justificantePropuesto")).isEqualTo("182" + ANIO + "000002");
        assertThat(jdbc.queryForObject("SELECT sha256 FROM modelo182_generacion WHERE entidad_id = ?", String.class,
                entidadA)).hasSize(64);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria WHERE entidad_id = ? AND accion = 'donativos.modelo182'"
                + " AND detalle::text NOT LIKE '%12345678Z%'", Long.class, entidadA)).isEqualTo(1L);

        // Sustitutiva: necesita el justificante anterior, distinto del nuevo.
        assertThat(campo(generar(tesorero, "182" + ANIO + "000002", "SUSTITUTIVA", null))).isEqualTo("justificanteAnterior");
        assertThat(campo(generar(tesorero, "182" + ANIO + "000002", "SUSTITUTIVA", "182" + ANIO + "000002")))
                .isEqualTo("justificanteAnterior");
        MvcResult sustitutiva = generar(tesorero, "182" + ANIO + "000002", "SUSTITUTIVA", "182" + ANIO + "000001");
        assertThat(estado(sustitutiva)).isEqualTo(200);
        String primera = new String(sustitutiva.getResponse().getContentAsByteArray(), StandardCharsets.ISO_8859_1)
                .split("\r\n")[0];
        assertThat(primera.substring(120, 135)).isEqualTo(" S182" + ANIO + "000001");
    }

    @Test
    void validaRegimenAnioYJustificante() throws Exception {
        String ana = crear(tesorero, BASE + "/donantes", fisica("Ana", "Pérez", "12345678Z", "14500"));
        donativo(ana, ANIO, "20");
        configurar(tesorero, "NO_ACOGIDA", "Ana", "957000000", 0);
        String revision = cuerpo(tesorero.hacer(get(MODELO).param("anio", String.valueOf(ANIO))));
        assertThat(JsonPath.<List<String>>read(revision, "$.errores[*].codigo")).containsExactly("no_acogida");
        // Sin año, el anterior.
        assertThat((Integer) JsonPath.read(cuerpo(tesorero.hacer(get(MODELO))), "$.anio")).isEqualTo(ANIO);
        assertThat(campo(tesorero.hacer(get(MODELO).param("anio", "2023")))).isEqualTo("anio");
        assertThat(campo(tesorero.hacer(get(MODELO).param("anio", String.valueOf(ANIO + 2))))).isEqualTo("anio");
        assertThat(campo(generar(tesorero, "1832025000001", "ORDINARIA", null))).isEqualTo("justificante");
        assertThat(campo(generar(tesorero, "18220250001", "ORDINARIA", null))).isEqualTo("justificante");
        // El año en curso se puede revisar, con aviso.
        String actual = cuerpo(tesorero.hacer(get(MODELO).param("anio", String.valueOf(ANIO + 1))));
        assertThat(JsonPath.<List<String>>read(actual, "$.avisos[*].codigo")).contains("anio_en_curso");
        assertThat(JsonPath.<List<String>>read(actual, "$.errores[*].codigo")).contains("sin_donativos");
        // Teléfono de 9 cifras.
        MvcResult mal = tesorero.hacerConCsrf(json(put(BASE + "/configuracion"),
                configuracion("LEY_49_2002", "Ana", "95700", 1)));
        assertThat(campo(mal)).isEqualTo("contactoTelefono");
    }

    @Test
    void avisaDeMenoresYDeNifQueNoEncajaConLaNaturaleza() throws Exception {
        String menor = crear(tesorero, "/api/censo/hermanos", """
                {"nombre": "Pablo", "apellido1": "Ruiz", "dni": "11111111H", "codigoPostal": "14500",
                 "fechaNacimiento": "%s"}""".formatted(LocalDate.of(ANIO - 10, 5, 1)));
        String pablo = crear(tesorero, BASE + "/donantes/desde-hermano/" + menor, "");
        String raro = crear(tesorero, BASE + "/donantes", fisica("Bar", "Raro", "A58000001", "14500"));
        donativo(pablo, ANIO, "10");
        donativo(raro, ANIO, "10");
        configurar(tesorero, "LEY_49_2002", "Ana", "957000000", 0);
        String revision = cuerpo(tesorero.hacer(get(MODELO).param("anio", String.valueOf(ANIO))));
        assertThat((Boolean) JsonPath.read(revision, "$.generable")).isTrue();
        assertThat(JsonPath.<List<String>>read(revision, "$.avisos[*].codigo"))
                .containsExactlyInAnyOrder("menor_14", "naturaleza_nif");
    }

    // --- Autorización y módulo ---------------------------------------------------------------------

    @Test
    void conVerSeRevisaPeroNoSeGenera() throws Exception {
        String ana = crear(tesorero, BASE + "/donantes", fisica("Ana", "Pérez", "12345678Z", "14500"));
        donativo(ana, ANIO, "20");
        configurar(tesorero, "IGLESIA_CATOLICA", "Ana", "957000000", 0);
        Navegador lector = personaCon(entidadA, "DONATIVOS:VER");
        assertThat(estado(lector.hacer(get(MODELO)))).isEqualTo(200);
        assertThat(estado(generar(lector, "182" + ANIO + "000001", "ORDINARIA", null))).isEqualTo(403);
        Navegador ajeno = personaCon(entidadA, "TESORERIA:EDITAR");
        assertThat(estado(ajeno.hacer(get(MODELO)))).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM modelo182_generacion WHERE entidad_id = ?", Long.class,
                entidadA)).isZero();

        jdbc.update("DELETE FROM entidad_modulo WHERE entidad_id = ? AND modulo = 'DONATIVOS'", entidadA);
        assertThat(estado(tesorero.hacer(get(MODELO)))).isEqualTo(404);
        assertThat(estado(generar(tesorero, "182" + ANIO + "000001", "ORDINARIA", null))).isEqualTo(404);
    }

    // --- Acceso cruzado --------------------------------------------------------------------------

    @Test
    void bNoVeNiDeclaraLosDonativosDeA() throws Exception {
        String ana = crear(tesorero, BASE + "/donantes", fisica("Ana", "Pérez", "12345678Z", "14500"));
        donativo(ana, ANIO, "20");
        configurar(tesorero, "IGLESIA_CATOLICA", "Ana", "957000000", 0);
        assertThat(estado(generar(tesorero, "182" + ANIO + "000001", "ORDINARIA", null))).isEqualTo(200);

        configurar(tesoreroB, "IGLESIA_CATOLICA", "Berta", "957111111", 0);
        String luis = crear(tesoreroB, BASE + "/donantes", fisica("Luis", "Gómez", "87654321X", "14500"));
        donativo(tesoreroB, luis, ANIO, "30");
        String revisionB = cuerpo(tesoreroB.hacer(get(MODELO).param("anio", String.valueOf(ANIO))));
        assertThat(revisionB).doesNotContain(ana).doesNotContain("678Z");
        assertThat(JsonPath.<List<Object>>read(revisionB, "$.historial")).isEmpty();
        MvcResult ficheroB = generar(tesoreroB, "182" + ANIO + "000001", "ORDINARIA", null);
        String texto = new String(ficheroB.getResponse().getContentAsByteArray(), StandardCharsets.ISO_8859_1);
        assertThat(texto.split("\r\n")).hasSize(2);
        assertThat(texto).doesNotContain("12345678Z").doesNotContain(cifA).contains("87654321X");
    }

    // --- Estabilización E10 ------------------------------------------------------------------------

    @Test
    void unImporteQueNoCabeEnElFicheroEsUnErrorDeLaRevision() throws Exception {
        String ana = crear(tesorero, BASE + "/donantes", fisica("Ana", "Pérez", "12345678Z", "14500"));
        String primero = donativo(ana, ANIO, "9999999999.99");
        // Diez donativos más del máximo (directamente en la base: la API no deja repetirlos tan seguidos).
        for (int i = 0; i < 10; i++) {
            jdbc.update("""
                    INSERT INTO donativo (id, entidad_id, donante_id, fecha, tipo, importe, medio, creado_por)
                    SELECT ?, entidad_id, donante_id, fecha, tipo, importe, medio, creado_por FROM donativo WHERE id = ?""",
                    UUID.randomUUID(), UUID.fromString(primero));
        }
        configurar(tesorero, "IGLESIA_CATOLICA", "Ana", "957000000", 0);
        String revision = cuerpo(tesorero.hacer(get(MODELO).param("anio", String.valueOf(ANIO))));
        assertThat(JsonPath.<List<String>>read(revision, "$.errores[*].codigo")).containsExactly("importe_excesivo");
        MvcResult fichero = generar(tesorero, "182" + ANIO + "000001", "ORDINARIA", null);
        assertThat(error(fichero)).isEqualTo("modelo182_con_errores");
    }

    @Test
    void unJustificanteDeOtroAnioNoSeReutiliza() throws Exception {
        String ana = crear(tesorero, BASE + "/donantes", fisica("Ana", "Pérez", "12345678Z", "14500"));
        donativo(ana, ANIO, "20");
        donativo(ana, ANIO - 1, "20");
        configurar(tesorero, "IGLESIA_CATOLICA", "Ana", "957000000", 0);
        assertThat(estado(generar(tesorero, "182" + ANIO + "000001", "ORDINARIA", null))).isEqualTo(200);
        // El mismo año sí (quien perdió el fichero sin presentarlo lo genera otra vez igual).
        assertThat(estado(generar(tesorero, "182" + ANIO + "000001", "ORDINARIA", null))).isEqualTo(200);
        MvcResult otroAnio = tesorero.hacerConCsrf(json(post(MODELO + "/" + (ANIO - 1) + "/fichero"), """
                {"justificante": "182%d000001", "tipo": "ORDINARIA", "justificanteAnterior": null}""".formatted(ANIO)));
        assertThat(campo(otroAnio)).isEqualTo("justificante");
    }

    // --- Ayudas ----------------------------------------------------------------------------------

    private MvcResult generar(Navegador quien, String justificante, String tipo, String anterior) throws Exception {
        String cuerpo = """
                {"justificante": "%s", "tipo": "%s", "justificanteAnterior": %s}"""
                .formatted(justificante, tipo, anterior == null ? "null" : "\"" + anterior + "\"");
        return quien.hacerConCsrf(json(post(MODELO + "/" + ANIO + "/fichero"), cuerpo));
    }

    private String donativo(String donante, int anio, String importe) throws Exception {
        return donativo(tesorero, donante, anio, importe);
    }

    private String donativo(Navegador quien, String donante, int anio, String importe) throws Exception {
        return crear(quien, BASE + "/donativos", """
                {"donanteId": "%s", "fecha": "%s", "tipo": "DINERARIO", "importe": "%s", "medio": "EFECTIVO",
                 "yaEnLibro": true}""".formatted(donante, LocalDate.of(anio, 6, 1), importe));
    }

    private void configurar(Navegador quien, String regimen, String contacto, String telefono, long version)
            throws Exception {
        MvcResult r = quien.hacerConCsrf(json(put(BASE + "/configuracion"),
                configuracion(regimen, contacto, telefono, version)));
        assertThat(estado(r)).as(cuerpo(r)).isEqualTo(200);
    }

    private static String configuracion(String regimen, String contacto, String telefono, long version) {
        return """
                {"regimen": "%s", "destino": "sus fines propios", "localidadFirma": "Puente Genil",
                 "firmanteNombre": "Juan Secretario", "firmanteCargo": "Secretario", "contactoNombre": "%s",
                 "contactoTelefono": "%s", "version": %d}""".formatted(regimen, contacto, telefono, version);
    }

    private static String fisica(String nombre, String apellido, String nif, String cp) {
        return """
                {"naturaleza": "FISICA", "nombre": "%s", "apellido1": "%s", "nif": "%s", "codigoPostal": %s}"""
                .formatted(nombre, apellido, nif, cp == null ? "null" : "\"" + cp + "\"");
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
