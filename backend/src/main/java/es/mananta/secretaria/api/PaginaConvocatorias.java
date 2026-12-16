package es.mananta.secretaria.api;

import java.util.List;

/** Página de convocatorias (S24), de la más reciente a la más antigua. */
public record PaginaConvocatorias(List<ConvocatoriaResumen> elementos, int pagina, int tamano, long total) {
}
