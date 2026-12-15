package es.mananta.acceso.api;

/** Situación del acceso a la aplicación de una ficha de hermano (S15). */
public enum EstadoAccesoHermano {
    /** No tiene acceso ni invitación pendiente. */
    SIN_ACCESO,
    /** Hay una invitación pendiente vinculada a la ficha. */
    INVITACION_PENDIENTE,
    /** Una persona con acceso activo está vinculada a la ficha. */
    CON_ACCESO,
    /** La persona vinculada está bloqueada en la entidad (S13). */
    BLOQUEADO
}
