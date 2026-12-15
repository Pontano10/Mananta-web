package es.mananta.censo.api;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Alta o corrección de un mandato SEPA (S17).
 *
 * @param referencia referencia única del mandato en la entidad: hasta 35 caracteres de
 *                   {@code A-Z 0-9 - / ? : ( ) . , ' +}, sin espacios, sin empezar ni acabar en «/» y
 *                   sin «//» (se pasa a mayúsculas)
 * @param fechaFirma fecha en que el deudor firmó el mandato (no futura)
 */
public record DatosMandato(
        @NotBlank @Size(max = 35) String referencia,
        @NotNull @PastOrPresent LocalDate fechaFirma,
        @Size(max = 500) @Pattern(regexp = "[^\\p{Cntrl}]*") String observacion) {
}
