package es.mananta.tesoreria.api;

import java.math.BigDecimal;

/**
 * Cuota de ingreso de la entidad y duración máxima de los pagos a plazos (S50).
 *
 * @param activa          si se ofrece cobrarla al dar de alta a un hermano
 * @param importe         {@code null} mientras no se haya puesto
 * @param duracionMaxima  meses que puede durar como mucho el pago de una cuota extraordinaria (12–60)
 */
public record CuotaIngresoVista(boolean activa, String concepto, BigDecimal importe, Fraccionamiento frecuencia,
        int plazos, int duracionMaxima) {
}
