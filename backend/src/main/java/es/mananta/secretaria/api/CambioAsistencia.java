package es.mananta.secretaria.api;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/** Asistencia de un convocado (S24). */
public record CambioAsistencia(@NotNull UUID convocadoId, @NotNull Asistencia asistencia) {
}
