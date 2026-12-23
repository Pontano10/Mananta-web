package es.mananta.facturacion.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Rectificativa por diferencias (S43): las líneas llevan solo lo que cambia (en negativo si baja). */
public record DatosRectificacion(@NotNull UUID clave, @NotNull CausaRectificacion causa,
        @NotBlank @Size(max = 500) String motivo,
        @NotEmpty @Size(max = 50) List<@NotNull @Valid DatosLineaFactura> lineas) {
}
