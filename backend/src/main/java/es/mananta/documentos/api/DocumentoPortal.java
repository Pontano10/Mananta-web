package es.mananta.documentos.api;

import java.time.Instant;
import java.util.UUID;

/** Documento en el portal (S23): solo la versión vigente. */
public record DocumentoPortal(UUID id, String titulo, String descripcion, UUID carpetaId, String nombre,
        String tipoMime, long tamano, int version, Instant actualizado) {
}
