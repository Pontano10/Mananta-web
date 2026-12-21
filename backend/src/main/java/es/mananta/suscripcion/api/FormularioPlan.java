package es.mananta.suscripcion.api;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Alta o cambio de un plan (S38). El orden de los tramos y que el último no tenga límite los comprueba el servicio. */
public record FormularioPlan(
        @NotBlank @Size(max = 80) String nombre,
        @Size(max = 500) String descripcion,
        @NotNull @Size(min = 1, max = 20) List<@NotNull @Valid TramoPlan> tramos) {
}
