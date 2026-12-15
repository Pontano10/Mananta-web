package es.mananta.censo.api;

/** Qué pasará con una fila del fichero de importación (S18). */
public enum ResultadoFila {
    /** Se dará de alta. */
    NUEVA,
    /** Ya está en el censo: se omite y no se modifica. */
    YA_EN_CENSO,
    /** Tiene algún error: mientras haya uno, no se importa nada. */
    ERROR
}
