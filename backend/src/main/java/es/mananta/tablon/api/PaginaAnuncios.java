package es.mananta.tablon.api;

import java.util.List;

/** Página de anuncios de Gestión (S21). */
public record PaginaAnuncios(List<AnuncioResumen> elementos, int pagina, int tamano, long total) {
}
