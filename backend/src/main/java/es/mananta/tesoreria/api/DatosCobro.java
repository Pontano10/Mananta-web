package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Cobro de un recibo. Sin {@code importe}, se cobra lo pendiente; sin {@code fecha}, hoy. */
public record DatosCobro(LocalDate fecha, @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal importe,
        @NotNull MedioCobro medio, @Size(max = 200) String nota, @NotNull Long version) {
}
