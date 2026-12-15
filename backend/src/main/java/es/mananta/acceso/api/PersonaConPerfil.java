package es.mananta.acceso.api;

import java.util.UUID;

/**
 * Persona con membresía activa que tiene alguno de los perfiles pedidos (S21): su ficha vinculada (o
 * {@code null}) y el nombre y correo de su cuenta.
 */
public record PersonaConPerfil(UUID usuarioId, UUID hermanoId, String nombre, String email) {
}
