package es.mananta.tesoreria.api;

import java.time.LocalDate;

import jakarta.validation.constraints.NotNull;

/** Fecha de cobro y fecha hasta la que entran los recibos (por defecto, fin del mes de la fecha de cobro). */
public record DatosVistaPreviaRemesa(@NotNull LocalDate fechaCobro, LocalDate hasta) {
}
