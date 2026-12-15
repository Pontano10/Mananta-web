package es.mananta.censo.api;

import java.time.LocalDate;

/**
 * Antigüedad de un hermano según la regla de su entidad (S16). Para quien está de baja, se cuenta hasta
 * la fecha de la baja.
 *
 * @param desde fecha desde la que cuenta (con la suma de periodos, la equivalente)
 * @param anios años completos
 * @param meses meses completos además de los años
 */
public record AntiguedadHermano(LocalDate desde, int anios, int meses) {
}
