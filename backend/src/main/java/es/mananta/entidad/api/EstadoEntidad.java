package es.mananta.entidad.api;

/**
 * Ciclo de vida de una entidad (ESPECIFICACION §2). {@link #SUSPENDIDA} impide entrar a sus miembros y
 * {@link #SOLO_LECTURA} rechaza toda escritura (S08). Lo cambia el SuperAdmin; la suscripción (E9) lo
 * cambiará también de forma automática.
 */
public enum EstadoEntidad {
    PRUEBA,
    ACTIVA,
    SOLO_LECTURA,
    SUSPENDIDA;

    public boolean permiteEntrar() {
        return this != SUSPENDIDA;
    }

    public boolean permiteEscribir() {
        return this == PRUEBA || this == ACTIVA;
    }
}
