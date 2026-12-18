package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Pago de una factura con su gasto en el libro ({@code movimientoId}) y, si se deshizo, el motivo. */
public record PagoFacturaVista(UUID id, LocalDate fecha, UUID cuentaId, String cuenta, BigDecimal importe, String nota,
        boolean vigente, String motivo, Instant deshecho, UUID movimientoId) {
}
