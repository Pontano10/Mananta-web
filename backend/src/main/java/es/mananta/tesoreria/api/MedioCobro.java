package es.mananta.tesoreria.api;

/** Cómo se ha cobrado un recibo: a mano (S29) o por domiciliación, al cargar una remesa (S30). */
public enum MedioCobro {
    EFECTIVO, TRANSFERENCIA, DOMICILIACION
}
