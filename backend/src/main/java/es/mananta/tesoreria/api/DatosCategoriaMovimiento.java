package es.mananta.tesoreria.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Alta o cambio de una categoría. El tipo (ingreso o gasto) solo cuenta en el alta; {@code version} en los cambios. */
public record DatosCategoriaMovimiento(TipoMovimiento tipo, @NotBlank @Size(max = 80) String nombre,
        @Size(max = 10) @Pattern(regexp = "^[0-9]*$", message = "Solo números.") String codigoPgc, Long version) {
}
