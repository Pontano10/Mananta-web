package es.mananta.tesoreria.api;

/** Por qué los recibos de un pagador no pueden ir en una remesa (S30). */
public enum MotivoExclusion {
    SIN_IBAN, SIN_MANDATO, MANDATO_CADUCADO, CUENTA_CAMBIADA
}
