package es.mananta.comun.ficheros;

import java.io.InputStream;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;

/**
 * Almacenamiento de contenido de ficheros (SeaweedFS en el VPS, S3 en AWS). Solo trabaja con claves:
 * los permisos, la entidad y los metadatos los gestiona {@link ServicioFicheros}. Los módulos usan
 * {@link ServicioFicheros}, nunca esta interfaz directamente.
 */
public interface Almacen {

    /** Guarda el contenido de {@code origen} con la clave indicada. */
    void guardar(String clave, Path origen, long tamano, String tipoMime);

    /** Abre el contenido. Quien llama cierra el flujo. */
    InputStream abrir(String clave);

    /** Borra el contenido; no falla si ya no existe. */
    void borrar(String clave);

    /**
     * Dirección firmada de descarga directa, válida durante {@code vida}. La respuesta lleva
     * {@code Content-Disposition: attachment} con {@code nombreDescarga}.
     */
    URI urlTemporal(String clave, Duration vida, String nombreDescarga, String tipoMime);
}
