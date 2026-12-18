package es.mananta.tesoreria.api;

import java.util.UUID;

import es.mananta.comun.validacion.Iban;
import es.mananta.comun.validacion.Nif;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Alta o cambio de un proveedor. NIF, teléfono e IBAN se guardan cifrados. Al cambiar: un IBAN vacío lo deja como
 * estaba (nunca se devuelve completo) y {@code quitarIban} lo borra. {@code version} en los cambios.
 */
public record DatosProveedor(@NotBlank @Size(max = 120) String nombre, @Nif @Size(max = 20) String nif,
        @Email @Size(max = 254) String correo, @Size(max = 30) String telefono, @Iban @Size(max = 42) String iban,
        Boolean quitarIban, UUID categoriaId, @Size(max = 500) String nota, Long version) {
}
