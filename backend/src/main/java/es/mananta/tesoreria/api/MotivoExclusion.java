package es.mananta.tesoreria.api;

/**
 * Por qué los recibos de un pagador no pueden ir en una remesa (S30). {@code RECIBOS_DEVUELTOS} (S31): el pagador
 * tiene recibos devueltos sin resolver; se vuelven a remesar a mano.
 */
public enum MotivoExclusion {
    SIN_IBAN, SIN_MANDATO, MANDATO_CADUCADO, CUENTA_CAMBIADA, RECIBOS_DEVUELTOS
}
