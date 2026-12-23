package es.mananta.tesoreria.api;

import java.time.LocalDate;
import java.util.UUID;

/** Una convocatoria celebrada que se puede cobrar por asistencia (S49); {@code cuotas}, las que ya la cobran. */
public record ConvocatoriaCobrable(UUID id, String titulo, LocalDate fecha, int presentes, int cuotas) {
}
