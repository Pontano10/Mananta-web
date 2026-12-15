package es.mananta.censo.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Cambio de datos que un hermano pide a Secretaría (S20). Un campo ausente ({@code null}) no se toca; un
 * campo vacío pide quitar el dato. Las reglas de formato son las de la ficha ({@link DatosHermano}).
 *
 * @param comentario otros cambios en texto libre (nombre, cuenta, datos de un dependiente…)
 */
public record DatosSolicitudCambio(
        @Email @Size(max = 254) String email,
        @Size(max = 30) @Pattern(regexp = "^[0-9 +().-]*$", message = "Solo números, espacios y los signos + ( ) . -")
        String telefono,
        @Size(max = 200) @Pattern(regexp = DatosHermano.TEXTO) String direccion,
        @Size(max = 10) @Pattern(regexp = "^[0-9A-Za-z -]*$") String codigoPostal,
        @Size(max = 100) @Pattern(regexp = DatosHermano.TEXTO) String localidad,
        @Size(max = 100) @Pattern(regexp = DatosHermano.TEXTO) String provincia,
        @Size(max = 1000) @Pattern(regexp = DatosHermano.TEXTO_LARGO) String comentario) {
}
