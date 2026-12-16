package es.mananta.tesoreria.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Anulación con motivo obligatorio. {@code version} solo se exige al anular un recibo. */
public record DatosAnulacion(@NotBlank @Size(max = 300) String motivo, Long version) {
}
