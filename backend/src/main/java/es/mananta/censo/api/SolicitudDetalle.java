package es.mananta.censo.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Solicitud de cambio de datos vista desde Gestión (S20), con el valor actual de la ficha y el propuesto de
 * cada campo. Mientras está pendiente, «actual» es el de la ficha ahora; resuelta, ya no se muestra.
 */
public record SolicitudDetalle(UUID id, HermanoReferencia hermano, EstadoSolicitud estado, List<Cambio> cambios,
        String comentario, Instant creadaEn, Instant resueltaEn, String motivoRechazo) {

    /** Un campo propuesto. {@code propuesto} nulo pide quitar el dato. */
    public record Cambio(String campo, String actual, String propuesto) {
    }
}
