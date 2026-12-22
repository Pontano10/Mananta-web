package es.mananta.donativos.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Motivo de la anulación de un donativo (queda en el donativo y en el apunte de rectificación). */
public record DatosAnulacionDonativo(@NotBlank @Size(max = 500) String motivo) {
}
