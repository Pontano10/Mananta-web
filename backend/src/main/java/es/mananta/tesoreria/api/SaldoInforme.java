package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Movimiento de una cuenta en el ejercicio (S35): saldo inicial, ingresos, gastos, traspasos que entran y salen y
 * saldo final. La fila de total lleva {@code cuentaId} nulo.
 */
public record SaldoInforme(UUID cuentaId, String nombre, TipoCuentaTesoreria tipo, boolean archivada,
        BigDecimal inicial, BigDecimal ingresos, BigDecimal gastos, BigDecimal traspasosEntrada,
        BigDecimal traspasosSalida, BigDecimal saldoFinal) {
}
