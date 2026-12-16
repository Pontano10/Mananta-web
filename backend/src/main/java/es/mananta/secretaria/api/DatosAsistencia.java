package es.mananta.secretaria.api;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Lote de cambios de asistencia (S24). */
public record DatosAsistencia(@NotNull @Size(min = 1, max = 5000) List<@Valid @NotNull CambioAsistencia> cambios) {
}
