package es.mananta.secretaria.api;

import java.time.LocalDate;
import java.util.UUID;

/** Un acta en el libro de actas (S25). {@code numero} es nulo hasta aprobarla. */
public record ActaResumen(
        UUID id,
        UUID convocatoriaId,
        String titulo,
        String tipoActo,
        LocalDate fechaReunion,
        EstadoActa estado,
        int anio,
        Integer numero,
        LocalDate fechaAprobacion) {
}
