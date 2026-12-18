package es.mananta.tesoreria.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Días de antelación del aviso de vencimiento (0 = sin correo; la tarjeta usa 7). */
public record ConfiguracionFacturas(@NotNull @Min(0) @Max(60) Integer avisoDias) {
}
