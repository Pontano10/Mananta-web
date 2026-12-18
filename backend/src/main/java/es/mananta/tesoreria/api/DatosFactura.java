package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Alta o cambio de una factura recibida. Sin vencimiento, vence el día de emisión; sin categoría, la del proveedor.
 * En una factura pagada o anulada solo cambia la nota. {@code version} en los cambios.
 */
public record DatosFactura(@NotNull UUID proveedorId, @NotBlank @Size(max = 40) String numero,
        @NotNull LocalDate fechaEmision, LocalDate fechaVencimiento, @NotBlank @Size(max = 200) String concepto,
        UUID categoriaId, @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal importe,
        @Size(max = 500) String nota, Long version) {
}
