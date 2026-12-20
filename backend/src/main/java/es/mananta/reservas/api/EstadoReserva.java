package es.mananta.reservas.api;

/** Situación de una reserva (S37). */
public enum EstadoReserva {
    /** Pedida por el hermano, pendiente de aprobar o rechazar. */
    PENDIENTE,
    /** Aprobada: ocupa el espacio y sale en el calendario como «ocupado». */
    APROBADA,
    /** Rechazada por la entidad, con motivo. */
    RECHAZADA,
    /** Cancelada: por el hermano mientras estaba pendiente o por la entidad una vez aprobada. */
    CANCELADA
}
