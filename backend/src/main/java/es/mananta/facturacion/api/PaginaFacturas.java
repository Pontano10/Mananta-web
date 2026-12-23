package es.mananta.facturacion.api;

import java.math.BigDecimal;
import java.util.List;

/** Facturas de un año (S43). {@code importeVigente} suma las no anuladas, rectificativas incluidas. */
public record PaginaFacturas(List<FacturaResumen> elementos, int pagina, int tamano, long total,
        BigDecimal importeVigente) {
}
