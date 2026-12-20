package es.mananta.reservas.api;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Alta o cambio de una franja (S36). {@code dias}: 1 = lunes … 7 = domingo. Las horas solo en {@code MEDIO_DIA} y
 * {@code HORAS}; las duraciones solo en {@code HORAS}. Sin coste, la franja es gratis; en {@code HORAS} el coste es
 * por hora. {@code version} en los cambios.
 */
public record DatosFranja(
        @NotBlank @Size(max = 60) String nombre,
        @NotNull TipoFranja tipo,
        LocalTime horaInicio,
        LocalTime horaFin,
        @Min(1) @Max(24) Integer duracionMinHoras,
        @Min(1) @Max(24) Integer duracionMaxHoras,
        @NotEmpty @Size(max = 7) List<@NotNull @Min(1) @Max(7) Integer> dias,
        @DecimalMin("0.01") @DecimalMax("99999.99") @Digits(integer = 5, fraction = 2) BigDecimal coste,
        Long version) {
}
