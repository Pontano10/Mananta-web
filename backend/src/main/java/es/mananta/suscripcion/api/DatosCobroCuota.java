package es.mananta.suscripcion.api;

import java.time.LocalDate;

import jakarta.validation.constraints.NotNull;

/** Cuota cobrada fuera de la remesa, por transferencia, en esa fecha (S39). */
public record DatosCobroCuota(@NotNull LocalDate fecha) {
}
