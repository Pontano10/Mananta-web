package es.mananta.facturacion.api;

/** Por qué se rectifica una factura completa (S43): decide el tipo que pide la AEAT. */
public enum CausaRectificacion {
    /** Descuento, devolución, operación que no llega a hacerse o IVA mal aplicado ({@code R1}). */
    IMPORTE_O_IVA,
    /** Cualquier otra ({@code R4}). */
    OTRA
}
