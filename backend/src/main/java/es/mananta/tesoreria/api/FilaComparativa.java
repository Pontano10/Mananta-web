package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Una categoría en la comparativa (S35): un importe por ejercicio, en el orden de las columnas. */
public record FilaComparativa(UUID categoriaId, String nombre, String codigoPgc, List<BigDecimal> importes) {
}
