package es.mananta.acceso.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Acceso a la aplicación vinculado a una ficha de hermano (S15).
 *
 * @param estado       situación del acceso
 * @param membresiaId  membresía vinculada (con acceso o bloqueado), si la hay
 * @param invitacionId invitación pendiente, si la hay
 * @param email        correo de la cuenta vinculada o de la invitación
 * @param perfiles     códigos de perfiles de la persona o de la invitación
 * @param caduca       caducidad de la invitación pendiente
 */
public record AccesoHermano(
        EstadoAccesoHermano estado,
        UUID membresiaId,
        UUID invitacionId,
        String email,
        List<String> perfiles,
        Instant caduca) {

    public static AccesoHermano sinAcceso() {
        return new AccesoHermano(EstadoAccesoHermano.SIN_ACCESO, null, null, null, List.of(), null);
    }
}
