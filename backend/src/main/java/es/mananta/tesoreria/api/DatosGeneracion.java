package es.mananta.tesoreria.api;

import jakarta.validation.constraints.NotNull;

/** Se generan los plazos de {@code ejercicio} que empiezan en el mes {@code hastaMes} (1–12) o antes. */
public record DatosGeneracion(@NotNull Integer ejercicio, @NotNull Integer hastaMes) {
}
