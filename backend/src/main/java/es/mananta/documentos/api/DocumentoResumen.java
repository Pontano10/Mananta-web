package es.mananta.documentos.api;

import java.time.Instant;
import java.util.UUID;

/** Fila de la lista de Gestión (S23), con los datos de la versión vigente. */
public record DocumentoResumen(UUID id, String titulo, UUID carpetaId, VisibilidadDocumento visibilidad,
        int versionVigente, String nombre, String tipoMime, long tamano, Instant actualizado) {
}
