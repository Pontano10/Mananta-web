package es.mananta.entidad.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Fila del listado de entidades de la plataforma. */
public record EntidadListada(
        UUID id,
        TipoEntidad tipo,
        String nombre,
        String localidad,
        EstadoEntidad estado,
        LocalDate finPrueba,
        Instant creado) {
}
