package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Cuenta de ingresos y gastos de un ejercicio (S35), por categoría y por meses, con el ejercicio anterior al lado si
 * existe ({@code anterior} nulo si no). Criterio de caja: la fecha del movimiento; las rectificaciones restan en su
 * categoría y los traspasos no cuentan. {@code provisional} si el ejercicio sigue abierto.
 */
public record InformeResultados(int ejercicio, String etiqueta, LocalDate inicio, LocalDate fin, boolean provisional,
        Integer anterior, String etiquetaAnterior, UUID cuentaId, String cuentaNombre, List<LineaResultado> ingresos,
        List<LineaResultado> gastos, BigDecimal totalIngresos, BigDecimal totalGastos, BigDecimal resultado,
        BigDecimal ingresosAnterior, BigDecimal gastosAnterior, BigDecimal resultadoAnterior, List<MesResultado> meses) {
}
