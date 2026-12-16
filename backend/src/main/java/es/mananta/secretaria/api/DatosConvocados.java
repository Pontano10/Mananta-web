package es.mananta.secretaria.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Hermanos que se añaden a una convocatoria ya enviada (S24). */
public record DatosConvocados(@NotNull @Size(min = 1, max = 200) List<@NotNull UUID> hermanos) {
}
