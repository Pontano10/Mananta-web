package es.mananta.documentos.api;

import java.util.UUID;

/** Carpeta del portal (S23): solo las que contienen, en ellas o debajo, algún documento que puedo ver. */
public record CarpetaPortal(UUID id, String nombre, UUID padreId) {
}
