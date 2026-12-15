package es.mananta.tablon.api;

import java.util.UUID;

/** Adjunto de un anuncio (S21): el id es el del fichero. */
public record AdjuntoVista(UUID id, String nombre, String tipoMime, long tamano) {
}
