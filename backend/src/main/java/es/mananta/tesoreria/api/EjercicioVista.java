package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Ejercicio contable con su resultado y saldos. {@code cerrable} indica si ya se puede cerrar (terminado y con los
 * anteriores cerrados); {@code confirmacion} es el texto que hay que escribir para cerrarlo.
 */
public record EjercicioVista(int ejercicio, String etiqueta, LocalDate inicio, LocalDate fin, EstadoEjercicio estado,
        Instant cerrado, BigDecimal ingresos, BigDecimal gastos, BigDecimal resultado, List<SaldoCuenta> saldos,
        boolean cerrable, String confirmacion) {
}
