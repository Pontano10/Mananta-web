package es.mananta.secretaria.api;

import java.time.LocalDate;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Aprobación de un acta (S25): fecha (no futura ni anterior a la reunión) y, opcional, en qué reunión. */
public record DatosAprobacion(@NotNull LocalDate fecha, @Size(max = 200) String aprobadaEn) {
}
