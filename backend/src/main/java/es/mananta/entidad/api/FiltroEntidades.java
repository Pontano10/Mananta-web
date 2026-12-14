package es.mananta.entidad.api;

/** Filtro del listado de plataforma. Todos los campos son opcionales. */
public record FiltroEntidades(String texto, TipoEntidad tipo, EstadoEntidad estado) {
}
