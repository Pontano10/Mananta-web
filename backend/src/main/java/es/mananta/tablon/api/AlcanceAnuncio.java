package es.mananta.tablon.api;

/**
 * A cuántos llega un anuncio (S21), para la confirmación de publicar: personas que lo verán (hermanos
 * activos y personas con los perfiles, sin repetir) y correos distintos que saldrían con el aviso.
 */
public record AlcanceAnuncio(long personas, long correos) {
}
