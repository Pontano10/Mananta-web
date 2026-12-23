package es.mananta.secretaria.api;

import java.util.List;

/** Página de convocatorias celebradas para el cobro por asistencia (S49). */
public record PaginaConvocatoriasCelebradas(List<ConvocatoriaCelebrada> elementos, int pagina, int tamano, long total) {
}
