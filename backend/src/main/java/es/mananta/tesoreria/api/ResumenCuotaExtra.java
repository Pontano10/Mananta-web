package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Una cuota extraordinaria en la lista; {@code recibos} y {@code total} son lo ya emitido.
 *
 * @param ingreso  si es la cuota de ingreso de un hermano (S50)
 * @param hermano  nombre del hermano, solo en las de ingreso
 */
public record ResumenCuotaExtra(UUID id, String concepto, BigDecimal importe, LocalDate fechaCargo, int plazos,
        AlcanceCuotaExtra alcance, EstadoCuotaExtra estado, int hermanos, int recibos, BigDecimal total,
        Fraccionamiento frecuencia, boolean ingreso, String hermano) {

    public ResumenCuotaExtra conHermano(String nombre) {
        return new ResumenCuotaExtra(id, concepto, importe, fechaCargo, plazos, alcance, estado, hermanos, recibos,
                total, frecuencia, ingreso, nombre);
    }
}
