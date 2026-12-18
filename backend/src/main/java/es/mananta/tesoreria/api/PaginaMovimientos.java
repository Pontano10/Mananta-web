package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.util.List;

/** Una página del libro con los totales de todo el filtro (no solo de la página). */
public record PaginaMovimientos(List<MovimientoVista> elementos, int pagina, int tamano, long total,
        BigDecimal ingresos, BigDecimal gastos, BigDecimal resultado) {
}
