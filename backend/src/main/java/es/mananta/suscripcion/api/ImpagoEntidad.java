package es.mananta.suscripcion.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

import es.mananta.entidad.api.EstadoEntidad;

/**
 * Impago abierto de una entidad (S40): cuotas devueltas sin cobrar, desde cuándo, fecha prevista de solo lectura
 * ({@code limite}) y, si ya pasó, cuándo se bloqueó o se suspendió.
 */
public record ImpagoEntidad(UUID id, UUID entidadId, String entidad, EstadoEntidad estadoEntidad, LocalDate inicio,
        long dias, int cuotas, BigDecimal importe, LocalDate limite, OffsetDateTime soloLectura,
        OffsetDateTime suspendida, int avisos, LocalDate ultimoAviso) {
}
