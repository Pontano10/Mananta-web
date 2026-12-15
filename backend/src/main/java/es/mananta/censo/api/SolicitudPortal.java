package es.mananta.censo.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Mi última solicitud de cambio de datos, vista desde el portal (S20).
 *
 * @param campos campos propuestos (nombres de la API), sin sus valores
 */
public record SolicitudPortal(UUID id, EstadoSolicitud estado, List<String> campos, String comentario,
        Instant creadaEn, Instant resueltaEn, String motivoRechazo) {
}
