package es.mananta.tesoreria.api;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

/** Forma de envío que se propone en cada remesa nueva y gastos de devolución por defecto (si faltan, no cambian). */
public record DatosConfiguracionRemesas(@NotNull FormaEnvioRemesa formaEnvio,
        @DecimalMin("0.00") @DecimalMax("100.00") @Digits(integer = 3, fraction = 2) BigDecimal gastosDevolucion) {
}
