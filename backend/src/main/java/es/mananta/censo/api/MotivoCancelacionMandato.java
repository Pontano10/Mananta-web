package es.mananta.censo.api;

/** Por qué se cancela un mandato SEPA (S17). */
public enum MotivoCancelacionMandato {
    /** El deudor lo revoca o firma uno nuevo. */
    PETICION_DEUDOR,
    /** Se quitó la cuenta de la ficha (automático). */
    CUENTA_RETIRADA,
    /** El hermano causó baja (automático). */
    BAJA_HERMANO,
    /** 36 meses sin adeudos (S30). */
    CADUCIDAD,
    OTRO
}
