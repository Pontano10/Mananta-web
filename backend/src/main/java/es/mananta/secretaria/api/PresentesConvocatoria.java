package es.mananta.secretaria.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Presentes de una convocatoria, para cobrar la asistencia desde Tesorería (S49).
 *
 * @param celebrada         si la lista de asistencia está cerrada
 * @param hermanos          fichas de los convocados marcados como presentes
 * @param presentesSinFicha presentes que solo tienen acceso (no se les puede emitir recibo)
 */
public record PresentesConvocatoria(UUID id, String titulo, LocalDate fecha, boolean celebrada, List<UUID> hermanos,
        int presentesSinFicha) {
}
