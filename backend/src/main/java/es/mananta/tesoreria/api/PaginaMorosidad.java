package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Pagadores con recibos vencidos y sin cobrar; los totales (y los de cada tramo de antigüedad) suman todo el filtro. */
public record PaginaMorosidad(List<FilaMorosidad> elementos, int pagina, int tamano, long total,
        BigDecimal totalPendiente, LocalDate hasta, BigDecimal hasta30, BigDecimal hasta90, BigDecimal hasta365,
        BigDecimal masDeUnAnio) {
}
