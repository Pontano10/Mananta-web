package es.mananta.tesoreria.api;

/** Cómo llega la remesa al banco (S30): fichero pain.008 o relación de cargos para darlos de alta a mano. */
public enum FormaEnvioRemesa {
    FICHERO_SEPA, MANUAL
}
