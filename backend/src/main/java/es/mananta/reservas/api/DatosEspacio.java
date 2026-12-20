package es.mananta.reservas.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Alta o cambio de un espacio reservable (S36). Las normas son texto llano. Sin antelaciones se usan 2 y 180 días.
 * {@code version} en los cambios.
 */
public record DatosEspacio(
        @NotBlank @Size(max = 100) String nombre,
        @Size(max = 500) String descripcion,
        @Min(1) @Max(10000) Integer aforo,
        @Size(max = 4000) String normas,
        @Min(0) @Max(90) Integer antelacionMinDias,
        @Min(1) @Max(730) Integer antelacionMaxDias,
        Long version) {
}
