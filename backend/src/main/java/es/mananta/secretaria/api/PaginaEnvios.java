package es.mananta.secretaria.api;

import java.util.List;

/** Página del registro de envíos (S26): del más reciente al más antiguo. */
public record PaginaEnvios(List<EnvioResumen> elementos, int pagina, int tamano, long total) {
}
