package es.mananta.acceso.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Persona con acceso a la entidad activa (S13), para quien gestiona sus accesos.
 *
 * @param id       identificador de la membresía (es lo que se usa en la API de usuarios)
 * @param perfiles códigos de sus perfiles en la entidad
 * @param estado   {@code ACTIVA} o {@code BLOQUEADA}
 * @param motivo   motivo del bloqueo, si lo hay
 * @param yo       si es la propia persona que consulta (no puede actuar sobre sí misma)
 * @param hermanoId ficha de hermano vinculada (S15), si la hay
 */
public record UsuarioEntidad(
        UUID id,
        String nombre,
        String email,
        List<String> perfiles,
        String estado,
        LocalDate desde,
        String motivo,
        boolean yo,
        UUID hermanoId) {
}
