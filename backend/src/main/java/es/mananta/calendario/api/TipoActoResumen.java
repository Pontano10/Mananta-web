package es.mananta.calendario.api;

import java.util.UUID;

/** Acto propio de una entidad (S11), como «Junta ordinaria» o «Salida procesional». */
public record TipoActoResumen(UUID id, String nombre) {
}
