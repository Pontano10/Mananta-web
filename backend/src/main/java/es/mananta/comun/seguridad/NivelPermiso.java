package es.mananta.comun.seguridad;

/** Nivel de acceso a un módulo. {@code EDITAR} incluye {@code VER} (ADR-0004). */
public enum NivelPermiso {
    VER,
    EDITAR;

    /** Permiso efectivo tal como viaja en el contexto y en {@code /api/yo}: {@code MODULO:NIVEL}. */
    public String de(Modulo modulo) {
        return modulo.name() + ":" + name();
    }
}
