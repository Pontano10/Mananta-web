package es.mananta.censo.api;

import java.time.LocalDate;
import java.util.UUID;

import es.mananta.comun.validacion.DniNie;
import es.mananta.comun.validacion.Iban;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Datos de alta o edición de una ficha de hermano (S15).
 *
 * @param numero      número de hermano; vacío en el alta para usar el siguiente libre
 * @param dni         DNI o NIE con su letra (opcional, único en la entidad)
 * @param fechaAlta   fecha de alta en la entidad; vacía en el alta para usar hoy
 * @param iban        en el alta, la cuenta (opcional). En la edición: vacío o ausente deja la que hay
 *                    (la API nunca la devuelve entera); con valor, la sustituye
 * @param quitarIban  en la edición, {@code true} borra la cuenta guardada (y cancela su mandato vigente)
 * @param categoriaId categoría de cuota (S17); vacía en el alta para usar la de por defecto y en la
 *                    edición para dejar la que tiene
 * @param pagadorId   hermano que paga sus cuotas (S17); vacío, se las paga él
 */
public record DatosHermano(
        @Positive @Max(9_999_999) Integer numero,
        @NotBlank @Size(max = 100) @Pattern(regexp = TEXTO) String nombre,
        @NotBlank @Size(max = 100) @Pattern(regexp = TEXTO) String apellido1,
        @Size(max = 100) @Pattern(regexp = TEXTO) String apellido2,
        @Size(max = 20) @DniNie String dni,
        @Past LocalDate fechaNacimiento,
        Sexo sexo,
        @PastOrPresent LocalDate fechaAlta,
        @Email @Size(max = 254) String email,
        @Size(max = 30) @Pattern(regexp = "^[0-9 +().-]*$", message = "Solo números, espacios y los signos + ( ) . -")
        String telefono,
        @Size(max = 200) @Pattern(regexp = TEXTO) String direccion,
        @Size(max = 10) @Pattern(regexp = "^[0-9A-Za-z -]*$") String codigoPostal,
        @Size(max = 100) @Pattern(regexp = TEXTO) String localidad,
        @Size(max = 100) @Pattern(regexp = TEXTO) String provincia,
        @Size(max = 42) @Iban String iban,
        Boolean quitarIban,
        @Size(max = 2000) @Pattern(regexp = TEXTO_LARGO) String observaciones,
        UUID categoriaId,
        UUID pagadorId) {

    /** Texto de una línea, sin caracteres de control. */
    static final String TEXTO = "[^\\p{Cntrl}]*";
    /** Texto de varias líneas: admite saltos de línea y tabuladores, ningún otro carácter de control. */
    static final String TEXTO_LARGO = "[^\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]*";
}
