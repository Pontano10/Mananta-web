package es.mananta.tesoreria.api;

import java.util.List;

/**
 * Una página de «mis recibos» (S32). {@code ejercicio}: el que se muestra (el pedido o, si no se pidió, el más
 * reciente con recibos). {@code ejercicios}: los que tienen recibos, del más reciente al más antiguo.
 * {@code resumen}: lo pendiente de todos los ejercicios.
 */
public record PaginaRecibosPortal(List<ReciboPortal> elementos, int pagina, int tamano, long total, int ejercicio,
        List<Integer> ejercicios, ResumenRecibosPortal resumen) {
}
