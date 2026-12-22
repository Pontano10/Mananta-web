package es.mananta.suscripcion.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Impagos de las entidades (S40): días de gracia desde la primera devolución hasta pasar a solo lectura y cada
 * cuántos días se repite el aviso (0 = sin recordatorios).
 */
public record ConfiguracionImpagos(@NotNull @Min(1) @Max(180) Integer diasGracia,
        @NotNull @Min(0) @Max(30) Integer diasAviso) {
}
