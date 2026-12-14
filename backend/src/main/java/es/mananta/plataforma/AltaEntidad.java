package es.mananta.plataforma;

import java.time.LocalDate;

import es.mananta.entidad.api.TipoEntidad;
import jakarta.validation.Valid;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.NotNull;

/** Alta de una entidad: tipo (no cambia después), fin del periodo de prueba y datos. */
record AltaEntidad(
        @NotNull TipoEntidad tipo,
        @FutureOrPresent LocalDate finPrueba,
        @NotNull @Valid FormularioEntidad datos) {
}
