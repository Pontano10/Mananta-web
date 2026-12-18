package es.mananta.tesoreria.api;

import java.time.Instant;
import java.util.List;

/** Factura con su fichero, su anulación y todos sus pagos (el vigente primero). */
public record FacturaDetalle(FacturaVista factura, String nota, String ficheroNombre, String ficheroTipo,
        Long ficheroTamano, String motivoAnulacion, Instant anulada, List<PagoFacturaVista> pagos) {
}
