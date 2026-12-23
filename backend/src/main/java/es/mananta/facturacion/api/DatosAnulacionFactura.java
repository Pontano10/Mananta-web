package es.mananta.facturacion.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Motivo de la anulación de una factura (S43). */
public record DatosAnulacionFactura(@NotBlank @Size(max = 500) String motivo) {
}
