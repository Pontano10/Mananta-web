package es.mananta.facturacion.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Factura nueva (S43). {@code clave} la genera el navegador al abrir el formulario: repetir el envío devuelve la misma
 * factura en vez de emitir otra. Sin {@code destinatario} es simplificada. {@code fechaOperacion}, solo si no es la de hoy.
 */
public record DatosFactura(@NotNull UUID clave, @Valid DatosDestinatario destinatario, LocalDate fechaOperacion,
        @NotEmpty @Size(max = 50) List<@NotNull @Valid DatosLineaFactura> lineas) {
}
