package es.mananta.secretaria.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Lo que se edita de un acta en borrador (S25). {@code cuerpo} es HTML: se sanea en el servidor.
 * {@code version} es la que se leyó; si otra persona la cambió entretanto, {@code 409 conflicto}.
 */
public record DatosActa(
        @NotBlank @Size(max = 200) String titulo,
        @Size(max = 200000) String cuerpo,
        @NotNull Boolean incluirAsistentes,
        @NotNull Long version) {
}
