package es.mananta.donativos.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import es.mananta.comun.validacion.Nif;

/**
 * Alta o cambio de un donante. El NIF es obligatorio (lo piden el certificado y el modelo 182); NIF y domicilio se
 * guardan cifrados. Los apellidos solo en personas físicas. {@code version} en los cambios.
 */
public record DatosDonante(@NotNull NaturalezaDonante naturaleza, @NotBlank @Size(max = 150) String nombre,
        @Size(max = 80) String apellido1, @Size(max = 80) String apellido2,
        @NotBlank @Nif @Size(max = 20) String nif, @Size(max = 200) String domicilio,
        @Pattern(regexp = "^\\d{5}$", message = "El código postal tiene 5 cifras.") String codigoPostal,
        @Size(max = 100) String localidad, @Email @Size(max = 254) String correo, @Size(max = 500) String nota,
        Long version) {
}
