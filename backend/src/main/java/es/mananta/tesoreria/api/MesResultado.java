package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Un mes del ejercicio en la cuenta de ingresos y gastos (S35), con el resultado acumulado hasta ese mes. */
public record MesResultado(int anio, int mes, LocalDate desde, LocalDate hasta, BigDecimal ingresos, BigDecimal gastos,
        BigDecimal resultado, BigDecimal acumulado) {
}
