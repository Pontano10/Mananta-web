package es.mananta.tesoreria.api;

/** Estado de una factura recibida (S34). «Vencida» no es un estado: es una pendiente con el vencimiento pasado. */
public enum EstadoFactura {
    PENDIENTE, PAGADA, ANULADA
}
