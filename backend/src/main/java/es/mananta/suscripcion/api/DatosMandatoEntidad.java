package es.mananta.suscripcion.api;

import java.time.LocalDate;

import es.mananta.comun.validacion.Iban;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Alta de un mandato de una entidad con Mananta (S39). */
public record DatosMandatoEntidad(@NotBlank @Size(max = 70) String titular, @NotBlank @Iban @Size(max = 50) String iban,
        @NotBlank @Size(max = 35) String referencia, @NotNull LocalDate fechaFirma) {
}
