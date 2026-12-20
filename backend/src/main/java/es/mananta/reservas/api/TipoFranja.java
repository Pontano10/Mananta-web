package es.mananta.reservas.api;

/** Cómo se reserva una franja (S36). */
public enum TipoFranja {
    /** El día entero, sin horas. */
    DIA_COMPLETO,
    /** De una hora a otra (por ejemplo, mañana o tarde). */
    MEDIO_DIA,
    /** Por horas enteras dentro de una ventana, con duración mínima y máxima; el coste es por hora. */
    HORAS
}
