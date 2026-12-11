package es.mananta.comun.auditoria;

/** Resultado de una acción auditada. */
public enum ResultadoAuditoria {
    /** La acción se hizo. */
    EXITO,
    /** Se rechazó por falta de permiso, acceso cruzado, usuario bloqueado… */
    DENEGADO,
    /** Falló por un error (p. ej. un login que auth-server no completó). */
    ERROR
}
