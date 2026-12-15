package es.mananta.acceso;

/** Estado de la pertenencia de una persona a una entidad. Las de baja quedan como historial. */
public enum EstadoMembresia {
    /** Puede entrar en la entidad. */
    ACTIVA,
    /** Bloqueada en esta entidad (S13): no entra, pero conserva sus perfiles para desbloquearla. */
    BLOQUEADA,
    /** Acceso retirado; para volver hay que invitarla de nuevo. */
    BAJA
}
