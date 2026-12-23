package es.mananta.censo.api;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Supresión de los datos de una ficha (S44).
 *
 * @param suprimidoEl    cuándo se suprimieron
 * @param conservarHasta hasta cuándo se conserva bloqueado lo que obliga la ley
 * @param anonimizadoEl  cuándo se anonimizó lo bloqueado, o {@code null} si aún no
 */
public record SupresionHermano(Instant suprimidoEl, LocalDate conservarHasta, Instant anonimizadoEl) {
}
