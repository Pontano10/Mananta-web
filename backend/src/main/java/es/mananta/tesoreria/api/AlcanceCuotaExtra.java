package es.mananta.tesoreria.api;

/** A quién se asigna una cuota extraordinaria. */
public enum AlcanceCuotaExtra {
    TODOS, CATEGORIAS, HERMANOS,
    /** Presentes de una convocatoria celebrada, con las categorías como filtro opcional (S49). */
    ASISTENTES
}
