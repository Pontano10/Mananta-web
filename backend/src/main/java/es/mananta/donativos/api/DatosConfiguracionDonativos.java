package es.mananta.donativos.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Cambio de la configuración del certificado, con su {@code version} (0 la primera vez). Persona de contacto
 * (apellidos y nombre) y teléfono de 9 cifras para el modelo 182, opcionales.
 */
public record DatosConfiguracionDonativos(@NotNull RegimenDonativos regimen, @NotBlank @Size(max = 300) String destino,
        @NotBlank @Size(max = 100) String localidadFirma, @NotBlank @Size(max = 150) String firmanteNombre,
        @NotBlank @Size(max = 100) String firmanteCargo, @Size(max = 40) String contactoNombre,
        @Pattern(regexp = "[0-9]{9}", message = "El teléfono tiene 9 cifras.") String contactoTelefono,
        @NotNull Long version) {
}
