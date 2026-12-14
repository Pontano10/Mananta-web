package es.mananta.ejemplo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import es.mananta.Navegador;
import es.mananta.PruebaAccesoCruzado;
import es.mananta.comun.ficheros.MuestrasFicheros;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

/**
 * Ficheros contra SeaweedFS real (Testcontainers): subida, descarga, tipos, límites, aislamiento entre
 * entidades y módulos, borrado y direcciones firmadas (S07).
 */
class FicherosIT extends PruebaAccesoCruzado {

    private static final String FICHEROS = "/api/pruebas/ficheros";

    @Autowired
    S3Client s3;

    @Test
    void subeYDescargaUnFicheroComoAdjunto() throws Exception {
        byte[] pdf = MuestrasFicheros.pdf();
        MvcResult subida = subir(deA, "Acta de junta — 2026.pdf", pdf);
        assertThat(subida.getResponse().getStatus()).isEqualTo(201);
        String cuerpo = subida.getResponse().getContentAsString();
        String id = JsonPath.read(cuerpo, "$.id");
        assertThat((String) JsonPath.read(cuerpo, "$.nombre")).isEqualTo("Acta de junta — 2026.pdf");
        assertThat((String) JsonPath.read(cuerpo, "$.tipoMime")).isEqualTo("application/pdf");
        assertThat((String) JsonPath.read(cuerpo, "$.sha256")).isEqualTo(sha256(pdf));

        MvcResult descarga = deA.hacer(get(FICHEROS + "/" + id + "/contenido"));
        assertThat(descarga.getResponse().getStatus()).isEqualTo(200);
        assertThat(descarga.getResponse().getContentAsByteArray()).isEqualTo(pdf);
        assertThat(descarga.getResponse().getContentType()).isEqualTo("application/pdf");
        assertThat(descarga.getResponse().getHeader("Content-Disposition"))
                .startsWith("attachment;")
                .contains("filename*=UTF-8''Acta%20de%20junta%20%E2%80%94%202026.pdf");
        assertThat(descarga.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(descarga.getResponse().getHeader("Content-Security-Policy")).contains("sandbox");
        assertThat(descarga.getResponse().getHeader("Cache-Control")).contains("no-store");
    }

    @Test
    void elContenidoSeGuardaConUnaClaveDeLaEntidadSinElNombreOriginal() throws Exception {
        String id = idDe(subir(deA, "Datos de Hermano.pdf", MuestrasFicheros.pdf()));

        Map<String, Object> fila = jdbc.queryForMap(
                "SELECT entidad_id, modulo, clave, tamano, subido_por FROM fichero WHERE id = ?::uuid", id);
        String clave = (String) fila.get("clave");
        assertThat(fila.get("entidad_id")).isEqualTo(entidadA);
        assertThat(fila.get("modulo")).isEqualTo("pruebas");
        assertThat(fila.get("subido_por")).isNotNull();
        assertThat(clave).matches("entidades/" + entidadA + "/pruebas/[0-9a-f-]{36}").doesNotContain("Hermano");
        assertThat(s3.headObject(p -> p.bucket(S3_BUCKET).key(clave)).contentLength())
                .isEqualTo(((Number) fila.get("tamano")).longValue());
    }

    @Test
    void unFicheroDeANoSeVeNiSeDescargaNiSeBorraDesdeB() throws Exception {
        String id = idDe(subir(deA, "acta.pdf", MuestrasFicheros.pdf()));
        String recurso = FICHEROS + "/" + id;

        comprobar404(deB.hacer(get(recurso)));
        comprobar404(deB.hacer(get(recurso + "/contenido")));
        comprobar404(deB.hacer(get(recurso + "/enlace")));
        comprobar404(deB.hacerConCsrf(delete(recurso)));

        assertThat(deA.hacer(get(recurso + "/contenido")).getResponse().getContentAsByteArray())
                .as("sigue intacto para A").isEqualTo(MuestrasFicheros.pdf());
    }

    @Test
    void unIdInexistenteRespondeIgualQueUnoDeOtraEntidad() throws Exception {
        String id = idDe(subir(deA, "acta.pdf", MuestrasFicheros.pdf()));

        MvcResult ajeno = deB.hacer(get(FICHEROS + "/" + id + "/contenido"));
        MvcResult inexistente = deB.hacer(get(FICHEROS + "/" + UUID.randomUUID() + "/contenido"));

        assertThat(ajeno.getResponse().getStatus()).isEqualTo(inexistente.getResponse().getStatus()).isEqualTo(404);
        assertThat((String) JsonPath.read(ajeno.getResponse().getContentAsString(), "$.error"))
                .isEqualTo(JsonPath.read(inexistente.getResponse().getContentAsString(), "$.error"));
    }

    @Test
    void unFicheroDeOtroModuloDeLaMismaEntidadNoSeVe() throws Exception {
        MvcResult subida = deA.hacerConCsrf(multipart(FICHEROS)
                .file(new MockMultipartFile("fichero", "nomina.pdf", "application/pdf", MuestrasFicheros.pdf()))
                .param("modulo", "otro"));
        assertThat(subida.getResponse().getStatus()).isEqualTo(201);
        String id = idDe(subida);

        comprobar404(deA.hacer(get(FICHEROS + "/" + id)));
        comprobar404(deA.hacer(get(FICHEROS + "/" + id + "/contenido")));
    }

    @Test
    void unEjecutableRenombradoAPdfSeRechaza() throws Exception {
        long antes = contarFicheros();

        MvcResult subida = subir(deA, "factura.pdf", MuestrasFicheros.ejecutable());

        assertThat(subida.getResponse().getStatus()).isEqualTo(422);
        assertThat((String) JsonPath.read(subida.getResponse().getContentAsString(), "$.error"))
                .isEqualTo("tipo_fichero_no_permitido");
        assertThat(contarFicheros()).as("no se guarda nada").isEqualTo(antes);
    }

    @Test
    void rechazaLosTiposQueElModuloNoAdmiteYLosVacios() throws Exception {
        assertThat(subir(deA, "carta.docx", MuestrasFicheros.docx()).getResponse().getStatus())
                .as("DOCX no está en la política del módulo").isEqualTo(422);
        assertThat(subir(deA, "logo.svg", MuestrasFicheros.svgConScript()).getResponse().getStatus()).isEqualTo(422);
        assertThat(subir(deA, "vacio.pdf", new byte[0]).getResponse().getStatus()).isEqualTo(422);
    }

    @Test
    void unFicheroMayorQueElLimiteDelModuloSeRechaza() throws Exception {
        byte[] grande = new byte[65 * 1024 + 1];
        System.arraycopy(MuestrasFicheros.pdf(), 0, grande, 0, MuestrasFicheros.pdf().length);
        long antes = contarFicheros();

        MvcResult subida = subir(deA, "grande.pdf", grande);

        assertThat(subida.getResponse().getStatus()).isEqualTo(413);
        assertThat((String) JsonPath.read(subida.getResponse().getContentAsString(), "$.error"))
                .isEqualTo("fichero_demasiado_grande");
        assertThat(contarFicheros()).isEqualTo(antes);
    }

    @Test
    void sinSesionNoSePuedeSubirNiDescargar() throws Exception {
        String id = idDe(subir(deA, "acta.pdf", MuestrasFicheros.pdf()));
        Navegador anonimo = new Navegador(mvc, AUTH);

        assertThat(anonimo.hacer(get(FICHEROS + "/" + id + "/contenido")).getResponse().getStatus()).isEqualTo(401);
        assertThat(subir(anonimo, "acta.pdf", MuestrasFicheros.pdf()).getResponse().getStatus())
                .isIn(401, 403);
    }

    @Test
    void borrarQuitaElRegistroYElContenidoDelAlmacen() throws Exception {
        String id = idDe(subir(deA, "acta.pdf", MuestrasFicheros.pdf()));
        String clave = jdbc.queryForObject("SELECT clave FROM fichero WHERE id = ?::uuid", String.class, id);

        assertThat(deA.hacerConCsrf(delete(FICHEROS + "/" + id)).getResponse().getStatus()).isEqualTo(204);

        comprobar404(deA.hacer(get(FICHEROS + "/" + id)));
        assertThatThrownBy(() -> s3.headObject(p -> p.bucket(S3_BUCKET).key(clave)))
                .isInstanceOf(NoSuchKeyException.class);
    }

    @Test
    void subirDescargarEnlazarYBorrarQuedanAuditadosEnLaEntidad() throws Exception {
        String id = idDe(subir(deA, "Acta de Persona Concreta.pdf", MuestrasFicheros.pdf()));
        deA.hacer(get(FICHEROS + "/" + id + "/contenido"));
        deA.hacer(get(FICHEROS + "/" + id + "/enlace"));
        deA.hacerConCsrf(delete(FICHEROS + "/" + id));

        List<Map<String, Object>> filas = jdbc.queryForList(
                "SELECT accion, entidad_id, usuario_id, detalle::text AS detalle FROM auditoria "
                        + "WHERE recurso = 'fichero' AND recurso_id = ? ORDER BY instante, id", id);
        assertThat(filas).extracting(f -> f.get("accion"))
                .containsExactly("fichero.subir", "fichero.descargar", "fichero.enlace", "fichero.borrar");
        assertThat(filas).allSatisfy(f -> {
            assertThat(f.get("entidad_id")).isEqualTo(entidadA);
            assertThat(f.get("usuario_id")).isNotNull();
            assertThat((String) f.get("detalle")).contains("\"modulo\"").doesNotContain("Persona Concreta");
        });
    }

    @Test
    void unIntentoFallidoDesdeOtraEntidadNoDejaRastroComoSiExistiera() throws Exception {
        String id = idDe(subir(deA, "acta.pdf", MuestrasFicheros.pdf()));

        comprobar404(deB.hacer(get(FICHEROS + "/" + id + "/contenido")));

        assertThat(jdbc.queryForList("SELECT accion FROM auditoria WHERE recurso_id = ? ORDER BY instante, id",
                String.class, id)).containsExactly("fichero.subir");
    }

    @Test
    void laDireccionFirmadaDescargaComoAdjuntoYSinFirmaNoHayAcceso() throws Exception {
        String id = idDe(subir(deA, "acta.pdf", MuestrasFicheros.pdf()));
        String clave = jdbc.queryForObject("SELECT clave FROM fichero WHERE id = ?::uuid", String.class, id);

        String url = JsonPath.read(deA.hacer(get(FICHEROS + "/" + id + "/enlace")).getResponse().getContentAsString(),
                "$.url");
        HttpClient http = HttpClient.newHttpClient();
        HttpResponse<byte[]> firmada = http.send(HttpRequest.newBuilder(URI.create(url)).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(firmada.statusCode()).isEqualTo(200);
        assertThat(firmada.body()).isEqualTo(MuestrasFicheros.pdf());
        assertThat(firmada.headers().firstValue("Content-Disposition")).get().asString().startsWith("attachment");
        assertThat(url).contains("X-Amz-Expires=60");

        HttpResponse<Void> sinFirma = http.send(
                HttpRequest.newBuilder(URI.create(urlS3() + "/" + S3_BUCKET + "/" + clave)).build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(sinFirma.statusCode()).as("el bucket no es público").isEqualTo(403);
    }

    @Test
    void laVidaDeLaDireccionFirmadaSeAcotaAlMaximo() throws Exception {
        String id = idDe(subir(deA, "acta.pdf", MuestrasFicheros.pdf()));

        String url = JsonPath.read(deA.hacer(get(FICHEROS + "/" + id + "/enlace").param("vida", "P7D"))
                .getResponse().getContentAsString(), "$.url");

        assertThat(url).contains("X-Amz-Expires=300");
    }

    private MvcResult subir(Navegador navegador, String nombre, byte[] contenido) throws Exception {
        return navegador.hacerConCsrf(multipart(FICHEROS)
                .file(new MockMultipartFile("fichero", nombre, "application/octet-stream", contenido)));
    }

    private static String idDe(MvcResult subida) throws Exception {
        assertThat(subida.getResponse().getStatus()).as("subida").isEqualTo(201);
        return JsonPath.read(subida.getResponse().getContentAsString(), "$.id");
    }

    private long contarFicheros() {
        return jdbc.queryForObject("SELECT count(*) FROM fichero", Long.class);
    }

    private static void comprobar404(MvcResult resultado) throws Exception {
        assertThat(resultado.getResponse().getStatus()).isEqualTo(404);
        assertThat((String) JsonPath.read(resultado.getResponse().getContentAsString(), "$.error"))
                .isEqualTo("no_encontrado");
    }

    private static String sha256(byte[] datos) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(datos));
    }
}
