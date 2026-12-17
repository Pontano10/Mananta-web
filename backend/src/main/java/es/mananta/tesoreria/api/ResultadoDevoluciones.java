package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.util.UUID;

/** Lo que se ha aplicado (S31): devoluciones, importe devuelto, recibos de gastos creados y su total. */
public record ResultadoDevoluciones(UUID importacionId, int devoluciones, int recibos, BigDecimal importe,
        int recibosGastos, BigDecimal gastos) {
}
