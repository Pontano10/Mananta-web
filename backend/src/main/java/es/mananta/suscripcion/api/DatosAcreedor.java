package es.mananta.suscripcion.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Guardar los datos de Mananta como acreedor (S39). Un {@code iban} vacío deja el que hubiera. */
public record DatosAcreedor(@NotBlank @Size(max = 70) String nombre, @Size(max = 50) String iban,
        @NotBlank @Size(max = 35) String identificador) {
}
