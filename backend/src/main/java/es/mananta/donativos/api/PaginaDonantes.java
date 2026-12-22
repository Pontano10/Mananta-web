package es.mananta.donativos.api;

import java.util.List;

/** Una página de donantes, por nombre. */
public record PaginaDonantes(List<DonanteVista> elementos, int pagina, int tamano, long total) {
}
