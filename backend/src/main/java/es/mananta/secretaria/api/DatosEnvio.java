package es.mananta.secretaria.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Nuevo envío con enlace seguro (S26). El {@code id} lo genera la SPA: repetir la petición con el mismo id
 * devuelve el envío ya creado. Sin asunto se usa «{Entidad} te envía documentación».
 */
public record DatosEnvio(
        @NotNull UUID id,
        @Size(max = 150) String asunto,
        @Size(max = 2000) String mensaje,
        @NotNull @Min(1) @Max(90) Integer dias,
        @NotNull @Size(min = 1, max = 10) List<@Valid @NotNull ElementoPedido> elementos,
        @NotNull @Valid DestinatariosEnvio destinatarios) {
}
