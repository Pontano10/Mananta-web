package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Marcar a mano un cargo como devuelto (S31). Fecha por defecto hoy; gastos 0 o vacío = sin gastos. */
public record DatosDevolucionManual(@NotBlank @Size(max = 4) String motivo, LocalDate fecha,
        @DecimalMin("0.00") @DecimalMax("100.00") @Digits(integer = 3, fraction = 2) BigDecimal gastos) {
}
