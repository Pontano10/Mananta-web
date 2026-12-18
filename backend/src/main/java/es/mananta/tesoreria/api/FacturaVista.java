package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Factura recibida en la lista. {@code vencida}: pendiente con el vencimiento pasado; {@code vencePronto}: pendiente
 * que vence dentro del plazo de aviso de la entidad.
 */
public record FacturaVista(UUID id, UUID proveedorId, String proveedor, String numero, LocalDate fechaEmision,
        LocalDate fechaVencimiento, String concepto, UUID categoriaId, String categoria, BigDecimal importe,
        EstadoFactura estado, boolean vencida, boolean vencePronto, boolean conFichero, long version) {
}
