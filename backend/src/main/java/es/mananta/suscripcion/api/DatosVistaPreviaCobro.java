package es.mananta.suscripcion.api;

import java.time.LocalDate;
import java.time.YearMonth;

import jakarta.validation.constraints.NotNull;

/** Mes que se cobra y fecha de cobro de una remesa de Mananta (S39). */
public record DatosVistaPreviaCobro(@NotNull YearMonth mes, @NotNull LocalDate fechaCobro) {
}
