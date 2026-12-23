package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Cobrar la cuota de ingreso a un hermano (S50).
 *
 * @param formaPago {@code null}: por el banco si quien paga tiene mandato vigente; si no, en ventanilla
 * @param previas   cuántas cuotas de ingreso emitidas tenía el hermano cuando se decidió cobrarle esta. Si ya no
 *                  coincide (doble clic, otra persona a la vez, reingreso) no se cobra otra: {@code 409}
 */
public record DatosCobroIngreso(@NotBlank @Size(max = 150) String concepto, @NotNull BigDecimal importe,
        @NotNull Fraccionamiento frecuencia, @NotNull @Min(1) @Max(60) Integer plazos,
        @NotNull LocalDate primerCobro, FormaPago formaPago, @NotNull @Min(0) Integer previas) {
}
