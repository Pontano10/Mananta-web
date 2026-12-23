package es.mananta.facturacion.api;

/** Estado de una factura emitida (S43). Nunca se borra: se anula. */
public enum EstadoFactura {
    VIGENTE,
    ANULADA
}
