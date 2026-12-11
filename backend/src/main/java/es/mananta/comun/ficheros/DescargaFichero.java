package es.mananta.comun.ficheros;

import java.nio.charset.StandardCharsets;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Respuesta HTTP de descarga de un fichero: siempre como adjunto, con el tipo guardado, sin caché
 * compartida y con una CSP que impide ejecutar nada aunque el navegador intentara mostrarlo.
 *
 * <pre>{@code
 * @GetMapping("/{id}/contenido")
 * ResponseEntity<InputStreamResource> descargar(@PathVariable UUID id) {
 *     return DescargaFichero.comoAdjunto(ficheros.abrir(POLITICA, id));
 * }
 * }</pre>
 */
public final class DescargaFichero {

    private DescargaFichero() {
    }

    public static ResponseEntity<InputStreamResource> comoAdjunto(ContenidoFichero fichero) {
        FicheroInfo info = fichero.info();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(info.tipoMime()))
                .contentLength(info.tamano())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(info.nombre(), StandardCharsets.UTF_8)
                        .build()
                        .toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(new InputStreamResource(fichero.contenido()));
    }
}
