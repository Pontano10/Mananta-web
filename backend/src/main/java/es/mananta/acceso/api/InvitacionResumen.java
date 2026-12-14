package es.mananta.acceso.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Invitación (acceso pendiente) de una entidad, para quien gestiona sus accesos.
 *
 * @param perfiles códigos de los perfiles que tendrá la persona al entrar
 * @param error    código estable de auth-server del último fallo de envío, si lo hubo
 */
public record InvitacionResumen(
        UUID id,
        String email,
        String nombre,
        List<String> perfiles,
        EstadoAcceso estado,
        EnvioInvitacion envio,
        String error,
        Instant creado,
        Instant enviado,
        Instant caduca,
        Instant aceptado) {
}
