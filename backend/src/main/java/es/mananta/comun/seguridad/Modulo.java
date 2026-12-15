package es.mananta.comun.seguridad;

/**
 * Módulos de la matriz de permisos (ADR-0004, ESPECIFICACION §3), en el orden en que se muestran. El
 * nombre se guarda en {@code permiso_perfil.modulo}: no se renombra sin migración.
 */
public enum Modulo {
    /** Datos, imagen, módulos, cargos y actos de la entidad (S10, S11). */
    CONFIGURACION,
    /** Usuarios, invitaciones, perfiles y matriz de permisos (S12, S13). */
    ACCESOS,
    /** Censo de hermanos (E3). */
    CENSO,
    /** Tablón de anuncios. */
    TABLON,
    /** Calendario de actos. */
    CALENDARIO,
    /** Documentos de la entidad. */
    DOCUMENTOS,
    /** Secretaría: convocatorias y actas (E5). */
    SECRETARIA,
    /** Tesorería: cuotas, recibos, remesas y contabilidad (E6, E7). */
    TESORERIA,
    /** Opcional: reservas de la sede (ESPECIFICACION §5). */
    RESERVAS,
    /** Opcional: donativos y certificados (ESPECIFICACION §7). */
    DONATIVOS,
    /** Opcional: facturas emitidas con VeriFactu (fase posterior). */
    FACTURACION
}
