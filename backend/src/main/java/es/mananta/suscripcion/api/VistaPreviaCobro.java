package es.mananta.suscripcion.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/** Vista previa de la remesa de Mananta de un mes (S39). */
public record VistaPreviaCobro(YearMonth mes, LocalDate fechaCobro, List<CargoPrevisto> cargos,
        List<EntidadExcluida> excluidas, int cuotas, BigDecimal total) {
}
