package es.mananta.suscripcion.api;

import java.util.List;

/** Página del listado de remesas de Mananta (S39). */
public record PaginaRemesasCobro(List<RemesaCobroResumen> elementos, long total, int pagina, int tamano) {
}
