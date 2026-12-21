package es.mananta.suscripcion.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Motivo obligatorio de una cancelación o anulación (S39). */
public record DatosMotivo(@NotBlank @Size(max = 300) String motivo) {
}
