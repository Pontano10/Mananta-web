package es.mananta.censo.api;

/** Filtro del censo por acceso a la aplicación (S19). */
public enum FiltroAcceso {
    TODOS,
    /** Con acceso activo o bloqueado. */
    CON_ACCESO,
    INVITACION_PENDIENTE,
    SIN_ACCESO
}
