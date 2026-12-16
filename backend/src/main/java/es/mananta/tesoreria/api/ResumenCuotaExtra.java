package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Una cuota extraordinaria en la lista; {@code recibos} y {@code total} son lo ya emitido. */
public record ResumenCuotaExtra(UUID id, String concepto, BigDecimal importe, LocalDate fechaCargo, int plazos,
        AlcanceCuotaExtra alcance, EstadoCuotaExtra estado, int hermanos, int recibos, BigDecimal total) {
}
