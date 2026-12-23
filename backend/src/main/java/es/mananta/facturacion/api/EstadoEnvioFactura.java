package es.mananta.facturacion.api;

/** Qué ha contestado Hacienda al último registro de la factura (S43). */
public enum EstadoEnvioFactura {
    PENDIENTE,
    ACEPTADO,
    ACEPTADO_CON_ERRORES,
    RECHAZADO
}
