package es.mananta.censo.api;

import java.time.LocalDate;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Baja de un hermano (S16).
 *
 * @param fecha       fecha de la baja; vacía, hoy
 * @param observacion nota opcional sobre la baja
 */
public record DatosBaja(
        @PastOrPresent LocalDate fecha,
        @NotNull MotivoBaja motivo,
        @Size(max = 500) @Pattern(regexp = DatosHermano.TEXTO_LARGO) String observacion) {
}
