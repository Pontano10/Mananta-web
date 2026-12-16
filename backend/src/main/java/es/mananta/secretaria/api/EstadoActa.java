package es.mananta.secretaria.api;

/** Ciclo de vida de un acta (S25): BORRADOR → APROBADA. Aprobada es inmutable. */
public enum EstadoActa {
    BORRADOR,
    APROBADA
}
