package es.mananta.censo.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Solicitud de cambio de datos en la lista de Gestión (S20). */
public record SolicitudResumen(UUID id, HermanoReferencia hermano, EstadoSolicitud estado, List<String> campos,
        boolean conComentario, Instant creadaEn, Instant resueltaEn) {
}
