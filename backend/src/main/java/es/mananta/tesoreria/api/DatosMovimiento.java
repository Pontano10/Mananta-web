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
 * Movimiento manual: ingreso o gasto (con categoría) o traspaso (con cuenta de destino). {@code version} en los
 * cambios.
 */
public record DatosMovimiento(@NotNull TipoMovimiento tipo, @NotNull LocalDate fecha, @NotNull UUID cuentaId,
        UUID cuentaDestinoId, UUID categoriaId,
        @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal importe,
        @NotBlank @Size(max = 200) String concepto, @Size(max = 500) String nota, Long version) {
}
