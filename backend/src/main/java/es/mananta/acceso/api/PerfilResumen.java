package es.mananta.acceso.api;

import java.util.UUID;

/** Perfil de una entidad. */
public record PerfilResumen(UUID id, String codigo, String nombre, TipoPerfil tipo, boolean editable) {
}
