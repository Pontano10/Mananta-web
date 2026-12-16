package es.mananta.calendario.api;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/**
 * Un evento del calendario (S22), con los instantes y su lectura en {@code Europe/Madrid}. {@code fechaFin}
 * es el último día del evento (incluido); {@code horaFin} es nula si no tiene hora de fin o es de todo el día.
 * {@code origen} dice si lo creó una persona o una convocatoria (S24), que entonces es {@code origenId}.
 */
public record EventoVista(
        UUID id,
        String titulo,
        TipoActoResumen tipoActo,
        Instant inicio,
        Instant fin,
        boolean todoElDia,
        LocalDate fechaInicio,
        LocalTime horaInicio,
        LocalDate fechaFin,
        LocalTime horaFin,
        String lugar,
        String descripcion,
        VisibilidadEvento visibilidad,
        boolean cancelado,
        OrigenEvento origen,
        UUID origenId) {
}
