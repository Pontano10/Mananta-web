package es.mananta.suscripcion.api;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Tramo de un plan (S38): hasta {@code hastaHermanos} hermanos activos se paga {@code importe} al mes.
 * {@code hastaHermanos} nulo = sin límite (solo el último tramo).
 */
public record TramoPlan(
        @Min(1) @Max(1_000_000) Integer hastaHermanos,
        @NotNull @DecimalMin("0.00") @DecimalMax("99999.99") @Digits(integer = 5, fraction = 2) BigDecimal importe) {
}
