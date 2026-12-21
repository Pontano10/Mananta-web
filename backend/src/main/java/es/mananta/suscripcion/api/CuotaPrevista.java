package es.mananta.suscripcion.api;

import java.math.BigDecimal;
import java.time.YearMonth;

/** Una cuota dentro de un cargo de la vista previa: la del mes (nueva) o una pendiente de antes (S39). */
public record CuotaPrevista(YearMonth mes, BigDecimal importe, String plan, long hermanos, boolean nueva) {
}
