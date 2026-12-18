package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Estado de tesorería de un ejercicio (S35): saldos por cuenta y total, lo pendiente de cobro (recibos de ese
 * ejercicio y anteriores sin cobrar, devueltos incluidos) y de pago (facturas recibidas hasta su fin y sin pagar), y la
 * posición neta orientativa (saldo + pendiente de cobro − pendiente de pago). Lo pendiente es a la fecha de hoy.
 */
public record EstadoTesoreria(int ejercicio, String etiqueta, LocalDate inicio, LocalDate fin, boolean provisional,
        List<SaldoInforme> cuentas, SaldoInforme total, long recibosPendientes, BigDecimal pendienteCobro,
        BigDecimal devuelto, BigDecimal vencidoCobro, long facturasPendientes, BigDecimal pendientePago,
        BigDecimal vencidoPago, BigDecimal posicionNeta, LocalDate fecha) {
}
