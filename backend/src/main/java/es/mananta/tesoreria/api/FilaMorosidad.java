package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Pagador con recibos vencidos (S29) y su deuda por antigüedad desde el vencimiento (S35): hasta 30 días, de 31 a 90,
 * de 91 a 365 y más de un año.
 */
public record FilaMorosidad(UUID pagadorId, Integer pagadorNumero, String pagadorNombre, long recibos,
        BigDecimal pendiente, LocalDate masAntiguo, BigDecimal hasta30, BigDecimal hasta90, BigDecimal hasta365,
        BigDecimal masDeUnAnio) {
}
