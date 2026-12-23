package es.mananta.tesoreria.api;

import java.math.BigDecimal;

/**
 * Lo que queda por pagar de los recibos que ve un hermano en el portal, de todos los ejercicios (S32).
 *
 * @param futuros       de los pendientes, cuántos tienen la fecha de cargo por llegar (S50)
 * @param importeFuturo lo que suman esos recibos
 */
public record ResumenRecibosPortal(long pendientes, BigDecimal importePendiente, long futuros, BigDecimal importeFuturo) {
}
