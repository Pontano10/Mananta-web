package es.mananta.donativos.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Motivo de la anulación de un donativo (queda en el donativo y en el apunte de rectificación).
 * {@code confirmarDeclarado} confirma anularlo aunque el modelo 182 de su año ya se haya generado (E10).
 */
public record DatosAnulacionDonativo(@NotBlank @Size(max = 500) String motivo, Boolean confirmarDeclarado) {
}
