package es.mananta.secretaria.api;

import java.time.LocalDate;
import java.util.UUID;

/** Una convocatoria celebrada que se puede cobrar por asistencia (S49): solo título, fecha y recuento. */
public record ConvocatoriaCelebrada(UUID id, String titulo, LocalDate fecha, int presentes) {
}
