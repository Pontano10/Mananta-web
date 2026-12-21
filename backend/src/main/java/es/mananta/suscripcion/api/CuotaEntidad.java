package es.mananta.suscripcion.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;

/** Cuota mensual de una entidad con Mananta (S39), con el importe congelado al generarla. */
public record CuotaEntidad(UUID id, UUID entidadId, String entidad, YearMonth mes, BigDecimal importe, String plan,
        int tramo, int hermanos, EstadoCuotaMensual estado, String remesaReferencia, String medioCobro,
        LocalDate fechaCobro, String motivo) {
}
