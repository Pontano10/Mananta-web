package es.mananta.tesoreria.api;

import java.math.BigDecimal;

import es.mananta.comun.validacion.Iban;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Alta o cambio de una cuenta. Sin {@code iban} en un cambio se conserva el guardado; {@code quitarIban} lo borra.
 * Sin {@code ejercicioApertura}, el ejercicio actual. {@code version} solo en los cambios.
 */
public record DatosCuentaTesoreria(@NotNull TipoCuentaTesoreria tipo, @NotBlank @Size(max = 80) String nombre,
        @Iban String iban, Boolean quitarIban, UsoCuenta uso,
        @Size(max = 10) @Pattern(regexp = "^[0-9]*$", message = "Solo números.") String codigoPgc,
        @Digits(integer = 10, fraction = 2) BigDecimal saldoApertura, Integer ejercicioApertura, Long version) {
}
