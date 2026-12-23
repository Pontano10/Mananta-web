package es.mananta.facturacion.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Factura en el listado (S43). {@code destinatario}, nulo en las simplificadas. */
public record FacturaResumen(UUID id, String numero, TipoFactura tipo, LocalDate fecha, String destinatario,
        BigDecimal total, EstadoFactura estado, EstadoEnvioFactura envio) {
}
