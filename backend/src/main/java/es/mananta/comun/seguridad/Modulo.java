package es.mananta.comun.seguridad;

/**
 * Módulos de la matriz de permisos (ADR-0004). S10 trae los que ya tienen API o se pueden activar;
 * cada épica añade el suyo al llegar.
 */
public enum Modulo {
    /** Datos, imagen y módulos de la entidad (S10). */
    CONFIGURACION,
    /** Usuarios, invitaciones y perfiles (S12, S13). */
    ACCESOS,
    /** Opcional: reservas de la sede (ESPECIFICACION §5). */
    RESERVAS,
    /** Opcional: donativos y certificados (ESPECIFICACION §7). */
    DONATIVOS,
    /** Opcional: facturas emitidas con VeriFactu (fase posterior). */
    FACTURACION
}
