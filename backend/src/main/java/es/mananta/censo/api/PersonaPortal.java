package es.mananta.censo.api;

import java.util.UUID;

/** Otro hermano citado en el portal (mi pagador o un dependiente), solo con número y nombre. */
public record PersonaPortal(UUID id, int numero, String nombre, String apellido1, String apellido2) {
}
