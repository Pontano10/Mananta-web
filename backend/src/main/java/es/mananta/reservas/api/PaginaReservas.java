package es.mananta.reservas.api;

import java.util.List;

/** Una página de reservas para la gestión (S37). */
public record PaginaReservas(List<ReservaVista> elementos, long total, int pagina, int tamano) {
}
