package es.mananta.tesoreria.api;

import java.util.List;

/** Una página de remesas, más recientes primero. */
public record PaginaRemesas(List<RemesaResumen> elementos, int pagina, int tamano, long total) {
}
