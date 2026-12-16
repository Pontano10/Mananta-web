package es.mananta.tesoreria.api;

/**
 * Estado de un recibo (S29). Lo calcula el servicio a partir de los cobros vigentes. S30 añadirá {@code REMESADO}
 * y S31 {@code DEVUELTO}.
 */
public enum EstadoRecibo {
    PENDIENTE, PARCIAL, COBRADO, ANULADO
}
