package es.mananta.tesoreria.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Cobro de lo pendiente de varios recibos del mismo pagador (S29). */
public record DatosCobroConjunto(@NotEmpty @Size(max = 100) List<@Valid ReciboVersion> recibos, LocalDate fecha,
        @NotNull MedioCobro medio, @Size(max = 200) String nota) {

    public record ReciboVersion(@NotNull UUID id, @NotNull Long version) {
    }
}
