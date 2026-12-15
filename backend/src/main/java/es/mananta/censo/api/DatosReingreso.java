package es.mananta.censo.api;

import java.time.LocalDate;

import jakarta.validation.constraints.PastOrPresent;

/** Reingreso de un hermano de baja (S16). Sin fecha, hoy. */
public record DatosReingreso(@PastOrPresent LocalDate fecha) {
}
