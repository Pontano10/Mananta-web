package es.mananta.donativos.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Cambio de la configuración del certificado, con su {@code version} (0 la primera vez). */
public record DatosConfiguracionDonativos(@NotNull RegimenDonativos regimen, @NotBlank @Size(max = 300) String destino,
        @NotBlank @Size(max = 100) String localidadFirma, @NotBlank @Size(max = 150) String firmanteNombre,
        @NotBlank @Size(max = 100) String firmanteCargo, @NotNull Long version) {
}
