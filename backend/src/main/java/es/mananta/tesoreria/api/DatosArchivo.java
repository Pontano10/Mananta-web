package es.mananta.tesoreria.api;

import jakarta.validation.constraints.NotNull;

/** Archivar ({@code true}) o recuperar ({@code false}) una cuenta o categoría. */
public record DatosArchivo(@NotNull Boolean archivada) {
}
