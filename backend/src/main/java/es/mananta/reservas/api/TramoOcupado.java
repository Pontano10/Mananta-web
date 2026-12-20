package es.mananta.reservas.api;

import java.time.LocalDate;
import java.time.LocalTime;

/** Un tramo ocupado por una reserva aprobada, sin decir de quién (S37). Sin horas, ocupa el día completo. */
public record TramoOcupado(LocalDate fecha, LocalTime horaInicio, LocalTime horaFin) {
}
