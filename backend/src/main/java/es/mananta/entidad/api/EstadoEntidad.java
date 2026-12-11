package es.mananta.entidad.api;

/**
 * Ciclo de vida de una entidad (ESPECIFICACION §2). Solo {@link #SUSPENDIDA} impide entrar; el modo
 * {@link #SOLO_LECTURA} lo aplica la suscripción más adelante.
 */
public enum EstadoEntidad {
    PRUEBA,
    ACTIVA,
    SOLO_LECTURA,
    SUSPENDIDA;

    public boolean permiteEntrar() {
        return this != SUSPENDIDA;
    }
}
