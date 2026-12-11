package es.mananta.comun.auditoria;

/** Resultado de una acción auditada. */
public enum ResultadoAuditoria {
    /** La acción se hizo. */
    EXITO,
    /** Se impidió por falta de permiso, acceso cruzado o usuario bloqueado. */
    DENEGADO,
    /** Se intentó y falló. */
    ERROR
}
