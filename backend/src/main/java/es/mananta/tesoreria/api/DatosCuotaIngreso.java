package es.mananta.tesoreria.api;

import java.math.BigDecimal;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Configuración de la cuota de ingreso (S50). El importe es obligatorio si está activa. */
public record DatosCuotaIngreso(@NotNull Boolean activa, @NotBlank @Size(max = 150) String concepto,
        BigDecimal importe, @NotNull Fraccionamiento frecuencia, @NotNull @Min(1) @Max(60) Integer plazos,
        @NotNull @Min(12) @Max(60) Integer duracionMaxima) {
}
