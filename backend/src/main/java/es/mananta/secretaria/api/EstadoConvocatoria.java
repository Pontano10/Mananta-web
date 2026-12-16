package es.mananta.secretaria.api;

/** Ciclo de vida de una convocatoria (S24): BORRADOR → CONVOCADA → CELEBRADA; CANCELADA desde las dos primeras. */
public enum EstadoConvocatoria {
    BORRADOR,
    CONVOCADA,
    CELEBRADA,
    CANCELADA
}
