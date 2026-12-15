package es.mananta.censo.api;

/** Motivo de una baja en el censo (S16). Tras {@link #FALLECIMIENTO} no hay reingreso. */
public enum MotivoBaja {
    VOLUNTARIA,
    IMPAGO,
    FALLECIMIENTO,
    EXPULSION,
    OTRO
}
