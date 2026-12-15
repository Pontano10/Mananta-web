package es.mananta.censo.api;

/**
 * Cuántos hermanos cumplen un filtro (S19), para avisar antes de sacar un listado: cuántos no tienen
 * dirección y cuántas etiquetas saldrían. Si pasan de 5.000 no se calculan los detalles ({@code null}).
 */
public record RecuentoCenso(long total, Long sinDireccion, Long etiquetas, int maximo) {
}
