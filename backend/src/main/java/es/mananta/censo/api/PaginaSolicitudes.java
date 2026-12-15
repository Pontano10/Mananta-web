package es.mananta.censo.api;

import java.util.List;

/** Página de solicitudes de cambio de datos (S20). */
public record PaginaSolicitudes(List<SolicitudResumen> elementos, int pagina, int tamano, long total) {
}
