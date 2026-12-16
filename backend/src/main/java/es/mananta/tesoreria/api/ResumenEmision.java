package es.mananta.tesoreria.api;

import java.math.BigDecimal;

/** Qué se emitiría (vista previa) o qué se ha emitido: {@code yaExistian} son recibos que ya estaban. */
public record ResumenEmision(int hermanos, int recibos, BigDecimal total, int yaExistian) {
}
