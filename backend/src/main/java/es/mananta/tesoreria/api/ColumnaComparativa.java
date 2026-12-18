package es.mananta.tesoreria.api;

import java.math.BigDecimal;

/** Un ejercicio en la comparativa (S35): totales, saldo final de todas las cuentas y hermanos con recibos emitidos. */
public record ColumnaComparativa(int ejercicio, String etiqueta, boolean provisional, BigDecimal ingresos,
        BigDecimal gastos, BigDecimal resultado, BigDecimal saldoFinal, long hermanosConRecibos) {
}
