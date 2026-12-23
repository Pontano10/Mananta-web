package es.mananta.facturacion.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Destinatario de una factura completa (S43): con NIF español y domicilio. */
public record DatosDestinatario(@NotBlank @Size(max = 120) String nombre, @NotBlank @Size(max = 20) String nif,
        @NotBlank @Size(max = 300) String domicilio) {
}
