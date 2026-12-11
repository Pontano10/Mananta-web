package es.mananta.comun.ficheros;

import java.time.Instant;
import java.util.UUID;

/** Datos de un fichero guardado, para los módulos y la API. */
public record FicheroInfo(
        UUID id, String modulo, String nombre, String tipoMime, long tamano, String sha256, Instant creado) {
}
