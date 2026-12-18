package es.mananta.tesoreria.api;

/** De dónde sale un movimiento del libro: tecleado a mano o apunte automático de un cobro, una remesa, el pago de una factura o su anulación. */
public enum OrigenMovimiento {
    MANUAL, COBRO, REMESA, RECTIFICACION, FACTURA
}
