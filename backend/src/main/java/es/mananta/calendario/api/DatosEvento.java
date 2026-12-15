package es.mananta.calendario.api;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Datos editables de un evento (S22). Fechas y horas son locales de {@code Europe/Madrid}: el servidor
 * las convierte. Con {@code todoElDia} se ignoran las horas; sin fecha de fin, termina el mismo día; sin
 * hora de fin, el evento no tiene hora de fin.
 */
public record DatosEvento(
        @NotBlank @Size(max = 150) String titulo,
        UUID tipoActoId,
        @NotNull LocalDate fechaInicio,
        LocalTime horaInicio,
        LocalDate fechaFin,
        LocalTime horaFin,
        boolean todoElDia,
        @Size(max = 200) String lugar,
        @Size(max = 2000) String descripcion,
        VisibilidadEvento visibilidad) {
}
