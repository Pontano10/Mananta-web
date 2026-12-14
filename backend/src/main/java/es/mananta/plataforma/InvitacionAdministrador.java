package es.mananta.plataforma;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Invitación del Administrador de una entidad por el SuperAdmin.
 *
 * @param email  correo de la persona; al entrar debe tenerlo verificado en auth-server
 * @param nombre nombre propuesto para su cuenta (opcional)
 */
public record InvitacionAdministrador(
        @NotBlank @Email @Size(max = 254) String email,
        @Size(max = 200) @Pattern(regexp = "[^\\p{Cntrl}]*") String nombre) {
}
