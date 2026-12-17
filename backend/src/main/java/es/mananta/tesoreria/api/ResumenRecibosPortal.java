package es.mananta.tesoreria.api;

import java.math.BigDecimal;

/** Lo que queda por pagar de los recibos que ve un hermano en el portal, de todos los ejercicios (S32). */
public record ResumenRecibosPortal(long pendientes, BigDecimal importePendiente) {
}
