package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Lo que debe un pagador a la fecha: recibos vencidos, importe pendiente y el vencimiento más antiguo. */
public record FilaMorosidad(UUID pagadorId, Integer pagadorNumero, String pagadorNombre, long recibos,
        BigDecimal pendiente, LocalDate masAntiguo) {
}
