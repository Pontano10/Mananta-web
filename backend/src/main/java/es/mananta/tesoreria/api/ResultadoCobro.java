package es.mananta.tesoreria.api;

import java.math.BigDecimal;

/** Lo que se ha cobrado o anulado: número de recibos e importe total. */
public record ResultadoCobro(int recibos, BigDecimal importe) {
}
