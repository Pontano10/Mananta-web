package es.mananta.facturacion.api;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Línea de una factura (S43): {@code base} es el importe sin IVA; negativo solo en rectificativas. */
public record DatosLineaFactura(@NotBlank @Size(max = 200) String descripcion,
        @NotNull @DecimalMin("-9999999.99") @DecimalMax("9999999.99") @Digits(integer = 7, fraction = 2) BigDecimal base,
        @NotNull TratamientoIva tratamiento) {
}
