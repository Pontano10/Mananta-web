package es.mananta.documentos.api;

import java.util.UUID;

/** Carpeta de la biblioteca (S23) con el número de documentos que contiene directamente. */
public record CarpetaVista(UUID id, String nombre, UUID padreId, int nivel, long documentos) {
}
