package es.mananta.plataforma;

import java.util.List;

import org.springframework.data.domain.Page;

/** Página de resultados: elementos, número de página (desde 0), tamaño y total. */
record Pagina<T>(List<T> elementos, int pagina, int tamano, long total) {

    static <T> Pagina<T> de(Page<T> pagina) {
        return new Pagina<>(pagina.getContent(), pagina.getNumber(), pagina.getSize(), pagina.getTotalElements());
    }
}
