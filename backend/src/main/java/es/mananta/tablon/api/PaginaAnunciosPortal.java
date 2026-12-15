package es.mananta.tablon.api;

import java.util.List;

/** Página de anuncios del portal (S21). */
public record PaginaAnunciosPortal(List<AnuncioPortalResumen> elementos, int pagina, int tamano, long total) {
}
