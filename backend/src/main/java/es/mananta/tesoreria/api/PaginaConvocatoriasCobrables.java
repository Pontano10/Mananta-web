package es.mananta.tesoreria.api;

import java.util.List;

/** Página de convocatorias celebradas para el cobro por asistencia (S49). */
public record PaginaConvocatoriasCobrables(List<ConvocatoriaCobrable> elementos, int pagina, int tamano, long total) {
}
