package es.mananta.acceso.api;

import java.util.List;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Datos para invitar a una persona a la entidad.
 *
 * @param email    correo al que llega la invitación; al entrar, la persona debe tenerlo verificado
 * @param nombre   nombre propuesto para su cuenta (opcional)
 * @param perfiles códigos de los perfiles de la entidad que tendrá
 */
public record NuevaInvitacion(
        @NotBlank @Email @Size(max = 254) String email,
        @Size(max = 200) @Pattern(regexp = "[^\\p{Cntrl}]*") String nombre,
        @NotEmpty @Size(max = 20) List<@NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{0,39}$") String> perfiles) {
}
