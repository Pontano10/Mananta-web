package es.mananta.secretaria.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Un acta con su texto, los datos de la reunión y sus diligencias (S25). {@code version} se devuelve al
 * guardar para detectar cambios de otra persona.
 */
public record ActaDetalle(
        UUID id,
        UUID convocatoriaId,
        String titulo,
        String cuerpo,
        boolean incluirAsistentes,
        EstadoActa estado,
        int anio,
        Integer numero,
        LocalDate fechaAprobacion,
        String aprobadaEn,
        Instant aprobadaMomento,
        String pdfHuella,
        DatosReunion reunion,
        List<DiligenciaVista> diligencias,
        long version,
        Instant creado,
        Instant actualizado) {
}
