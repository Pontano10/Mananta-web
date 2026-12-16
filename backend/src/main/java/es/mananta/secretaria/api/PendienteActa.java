package es.mananta.secretaria.api;

import java.time.LocalDate;
import java.util.UUID;

/** Convocatoria celebrada que aún no tiene acta (S25). */
public record PendienteActa(UUID convocatoriaId, String titulo, String tipoActo, LocalDate fecha) {
}
