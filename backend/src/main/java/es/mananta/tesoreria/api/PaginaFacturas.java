package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.util.List;

/** Una página de facturas con los importes pendiente y vencido de todo el filtro. */
public record PaginaFacturas(List<FacturaVista> elementos, int pagina, int tamano, long total, BigDecimal importe,
        BigDecimal pendiente, BigDecimal vencido) {
}
