package es.mananta.plataforma;

import java.time.LocalDate;

import es.mananta.entidad.api.EstadoEntidad;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Cambio de estado de una entidad. El motivo es obligatorio y queda auditado. */
record CambioEstado(
        @NotNull EstadoEntidad estado,
        @NotBlank @Size(max = 500) String motivo,
        @FutureOrPresent LocalDate finPrueba) {
}
