package es.mananta.secretaria.api;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import es.mananta.calendario.api.TipoActoResumen;

/** Una convocatoria en la lista de Gestión (S24). */
public record ConvocatoriaResumen(
        UUID id,
        String titulo,
        TipoActoResumen tipoActo,
        LocalDate fecha,
        LocalTime horaPrimera,
        LocalTime horaSegunda,
        Instant primera,
        String lugar,
        EstadoConvocatoria estado,
        DestinoConvocatoria destino,
        int convocados,
        int presentes) {
}
