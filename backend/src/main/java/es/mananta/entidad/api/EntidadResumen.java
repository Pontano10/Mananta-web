package es.mananta.entidad.api;

import java.util.UUID;

/** Datos mínimos de una entidad para otros módulos (selector de entidad, contexto). */
public record EntidadResumen(UUID id, String nombre, TipoEntidad tipo, EstadoEntidad estado) {
}
