package es.mananta.secretaria.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * A quién va un envío (S26): todos los hermanos activos o una selección de perfiles y hermanos. Solo reciben
 * los hermanos activos con correo en su ficha.
 */
public record DestinatariosEnvio(
        @NotNull DestinoConvocatoria destino,
        @Size(max = 200) List<UUID> perfiles,
        @Size(max = 5000) List<UUID> hermanos) {

    public List<UUID> perfilesONada() {
        return perfiles == null ? List.of() : perfiles;
    }

    public List<UUID> hermanosONada() {
        return hermanos == null ? List.of() : hermanos;
    }
}
