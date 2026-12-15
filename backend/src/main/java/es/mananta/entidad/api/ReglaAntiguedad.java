package es.mananta.entidad.api;

/**
 * Cómo cuenta la antigüedad de un hermano que ha causado baja y ha vuelto (S16). La elige cada entidad
 * en su configuración; por defecto, {@link #PERIODO_ACTUAL}.
 */
public enum ReglaAntiguedad {
    /** Solo cuenta desde el último alta (o reingreso). */
    PERIODO_ACTUAL,
    /** Suma todos los periodos de pertenencia, descontando el tiempo de baja. */
    SUMA_PERIODOS,
    /** Desde la primera alta, sin descontar las bajas. */
    PRIMERA_ALTA
}
