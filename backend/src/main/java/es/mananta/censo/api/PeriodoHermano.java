package es.mananta.censo.api;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Un periodo de pertenencia de un hermano (S16): de un alta (o reingreso) a su baja, o abierto si
 * sigue de alta.
 */
public record PeriodoHermano(
        UUID id,
        LocalDate fechaAlta,
        LocalDate fechaBaja,
        MotivoBaja motivoBaja,
        String observacionBaja) {
}
