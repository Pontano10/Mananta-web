package es.mananta.censo.api;

/** Estado de una solicitud de cambio de datos (S20). Solo {@link #PENDIENTE} admite cambios. */
public enum EstadoSolicitud {
    PENDIENTE,
    APLICADA,
    RECHAZADA,
    ANULADA
}
