package es.mananta.suscripcion.api;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Cuota mensual de una entidad calculada al momento (S38): hermanos activos de hoy, tramo que les toca y su importe.
 * Sin plan, {@code planId}, {@code tramo} e {@code importe} son nulos.
 *
 * @param tramo número de orden del tramo aplicado (desde 1)
 */
public record CuotaMensual(UUID planId, String planNombre, long hermanosActivos, Integer tramo, BigDecimal importe) {
}
