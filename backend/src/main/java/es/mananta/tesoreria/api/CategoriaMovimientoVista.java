package es.mananta.tesoreria.api;

import java.util.UUID;

/** Categoría de ingreso o de gasto. {@code sistema} marca las que usan los apuntes automáticos de los cobros. */
public record CategoriaMovimientoVista(UUID id, TipoMovimiento tipo, String nombre, String codigoPgc, boolean sistema,
        boolean archivada, long version) {
}
