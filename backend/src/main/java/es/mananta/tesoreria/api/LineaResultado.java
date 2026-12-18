package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Importe de una categoría en la cuenta de ingresos y gastos (S35): el del ejercicio, su peso sobre el total de su
 * tipo (en %), el del ejercicio anterior y la diferencia. {@code variacion} (en %) es nula si el anterior es cero o no
 * hay ejercicio anterior.
 */
public record LineaResultado(UUID categoriaId, String nombre, String codigoPgc, boolean archivada, BigDecimal importe,
        BigDecimal porcentaje, BigDecimal anterior, BigDecimal diferencia, BigDecimal variacion) {
}
