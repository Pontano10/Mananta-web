package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Un pago vigente de un recibo, visto desde el portal (S32): sin nota ni quién lo registró. */
public record PagoPortal(LocalDate fecha, BigDecimal importe, MedioCobro medio) {
}
