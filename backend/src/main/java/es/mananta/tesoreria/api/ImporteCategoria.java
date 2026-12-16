package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.util.UUID;

/** Cuota anual de una categoría en un ejercicio; {@code importeAnual} es {@code null} si aún no se ha puesto. */
public record ImporteCategoria(UUID categoriaId, String nombre, boolean activa, BigDecimal importeAnual) {
}
