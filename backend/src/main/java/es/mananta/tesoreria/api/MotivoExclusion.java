package es.mananta.tesoreria.api;

/**
 * Por qué los recibos de un pagador no pueden ir en una remesa (S30). {@code RECIBOS_DEVUELTOS} (S31): el pagador
 * tiene recibos devueltos sin resolver; se vuelven a remesar a mano. {@code IBAN_INVALIDO} y {@code NOMBRE_INVALIDO}
 * (estabilización E6): el IBAN no supera el control mod-97 o el titular no tiene ningún carácter admitido por SEPA.
 */
public enum MotivoExclusion {
    SIN_IBAN, SIN_MANDATO, MANDATO_CADUCADO, CUENTA_CAMBIADA, RECIBOS_DEVUELTOS, IBAN_INVALIDO, NOMBRE_INVALIDO
}
