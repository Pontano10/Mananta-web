package es.mananta.secretaria.api;

/** Elemento en la página pública de un enlace (S26). Se descarga por su orden, nunca por id. */
public record ElementoEnlaceVista(int orden, TipoElementoEnvio tipo, String titulo, boolean disponible) {
}
