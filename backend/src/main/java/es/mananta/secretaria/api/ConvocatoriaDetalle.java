package es.mananta.secretaria.api;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import es.mananta.acceso.api.PerfilResumen;
import es.mananta.calendario.api.TipoActoResumen;
import es.mananta.censo.api.HermanoReferencia;

/**
 * Una convocatoria en Gestión (S24), con su orden del día, destinatarios elegidos, quórum y lo que se puede
 * hacer con ella ahora. {@code actaId}, si ya tiene acta (S25). Los convocados van aparte ({@code /convocados}).
 */
public record ConvocatoriaDetalle(
        UUID id,
        String titulo,
        TipoActoResumen tipoActo,
        LocalDate fecha,
        LocalTime horaPrimera,
        LocalTime horaSegunda,
        Instant primera,
        Instant segunda,
        String lugar,
        String observaciones,
        List<String> puntos,
        DestinoConvocatoria destino,
        List<PerfilResumen> perfiles,
        List<HermanoReferencia> hermanos,
        EstadoConvocatoria estado,
        UUID eventoId,
        QuorumVista quorum,
        boolean asistenciaAbierta,
        int avisosCambio,
        Instant convocadaEn,
        Instant celebradaEn,
        Instant canceladaEn,
        Instant creado,
        Instant actualizado,
        UUID actaId) {
}
