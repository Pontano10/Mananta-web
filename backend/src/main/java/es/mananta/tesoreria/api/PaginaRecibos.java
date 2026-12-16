package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.util.List;

/** Una página de recibos; {@code pagina} empieza en 0 y {@code totalImporte} suma todo el filtro. */
public record PaginaRecibos(List<ReciboVista> elementos, int pagina, int tamano, long total, BigDecimal totalImporte) {
}
