package es.mananta.secretaria.api;

import java.util.List;

/** Página del libro de actas (S25): de la más reciente a la más antigua. */
public record PaginaActas(List<ActaResumen> elementos, int pagina, int tamano, long total) {
}
