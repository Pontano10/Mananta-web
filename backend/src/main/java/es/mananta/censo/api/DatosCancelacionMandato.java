package es.mananta.censo.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Cancelación de un mandato vigente a mano (S17). */
public record DatosCancelacionMandato(
        @NotNull MotivoCancelacionMandato motivo,
        @Size(max = 500) @Pattern(regexp = "[^\\p{Cntrl}]*") String observacion) {
}
