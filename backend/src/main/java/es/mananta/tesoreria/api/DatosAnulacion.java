package es.mananta.tesoreria.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Anulación con motivo obligatorio. {@code version} solo se exige al anular un recibo. {@code confirmado}: al anular
 * una remesa ya descargada o con la fecha de cobro alcanzada, quien anula confirma que el banco no la cobró.
 */
public record DatosAnulacion(@NotBlank @Size(max = 300) String motivo, Long version, Boolean confirmado) {
}
