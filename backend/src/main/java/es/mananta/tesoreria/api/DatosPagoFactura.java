package es.mananta.tesoreria.api;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.Size;

/** Pago de una factura por su total. Sin fecha, hoy; sin cuenta, la de transferencias y remesas. */
public record DatosPagoFactura(LocalDate fecha, UUID cuentaId, @Size(max = 500) String nota, Long version) {
}
