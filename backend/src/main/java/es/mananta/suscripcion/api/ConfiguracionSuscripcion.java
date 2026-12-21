package es.mananta.suscripcion.api;

import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Días de prueba de las altas nuevas y plan que se les asigna (S38). Sin plan por defecto, nulo. */
public record ConfiguracionSuscripcion(@NotNull @Min(1) @Max(365) Integer diasPrueba, UUID planPorDefectoId) {
}
