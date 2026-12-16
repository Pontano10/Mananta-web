package es.mananta.documentos.api;

import java.util.UUID;

/** Versión vigente de un documento en el momento de enviarlo por enlace (S26). */
public record VersionParaEnvio(UUID documentoId, UUID versionId, int numero, String titulo) {
}
