package es.mananta.censo.api;

/** Estado de un mandato SEPA (S17). Solo uno vigente por hermano. */
public enum EstadoMandato {
    VIGENTE,
    CANCELADO,
    /** Sin adeudos en 36 meses (Rulebook SDD Core): lo marcará la generación de remesas (S30). */
    CADUCADO
}
