package es.mananta.documentos.api;

import java.time.Instant;
import java.util.UUID;

/** Versión de un documento (S23). La vigente es la de número más alto. */
public record VersionVista(UUID id, int numero, String nombre, String tipoMime, long tamano, String nota,
        String subidoPor, Instant subido, boolean vigente) {
}
