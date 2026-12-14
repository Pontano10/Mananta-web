package es.mananta.entidad.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Ficha completa de una entidad para el SuperAdmin (incluye el IBAN en claro). */
public record EntidadDetalle(
        UUID id,
        TipoEntidad tipo,
        String slug,
        EstadoEntidad estado,
        String motivoEstado,
        LocalDate finPrueba,
        UUID logoFicheroId,
        DatosEntidad datos,
        Instant creado,
        Instant actualizado) {
}
