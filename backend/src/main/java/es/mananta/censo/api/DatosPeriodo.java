package es.mananta.censo.api;

import java.time.LocalDate;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Corrección del historial (S16): un periodo antiguo que se añade o uno que se corrige. Un periodo
 * cerrado lleva fecha y motivo de baja; solo el periodo en curso va sin baja.
 */
public record DatosPeriodo(
        @NotNull @PastOrPresent LocalDate fechaAlta,
        @PastOrPresent LocalDate fechaBaja,
        MotivoBaja motivoBaja,
        @Size(max = 500) @Pattern(regexp = DatosHermano.TEXTO_LARGO) String observacionBaja) {
}
