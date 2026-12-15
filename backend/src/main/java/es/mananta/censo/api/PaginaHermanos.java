package es.mananta.censo.api;

import java.util.List;

/** Una página del censo. {@code pagina} empieza en 0. */
public record PaginaHermanos(List<HermanoListado> elementos, int pagina, int tamano, long total) {
}
