package es.mananta.censo.api;

/** Orden del listado del censo (S16). En todos, a igualdad, por número. */
public enum OrdenCenso {
    NUMERO,
    /** Por apellidos y nombre. */
    NOMBRE,
    /** Primero los activos, de más a menos antigüedad; después los de baja. */
    ANTIGUEDAD
}
