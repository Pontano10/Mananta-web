package es.mananta.secretaria.api;

/**
 * Petición de la página pública de un enlace (S26). Sin validación declarativa a propósito: un token mal
 * formado responde igual que uno inexistente ({@code 404 enlace_no_disponible}).
 *
 * @param elemento orden del elemento que se descarga (solo al descargar)
 */
public record PeticionEnlace(String token, Integer elemento) {
}
