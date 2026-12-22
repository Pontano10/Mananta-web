package es.mananta.tesoreria.api;

import java.time.LocalDate;
import java.util.List;

/**
 * La cuota de ingreso de un hermano (S50): lo que ya se le ha cobrado y lo que se propone.
 *
 * @param fechaPropuesta la de su alta, o la de hoy si aquella queda fuera de los ejercicios que se pueden cobrar
 * @param conMandato     si quien paga tiene un mandato SEPA vigente
 * @param cobradas       cuotas de ingreso ya emitidas, de la más reciente a la más antigua
 * @param configuracion  la cuota de ingreso de la entidad, para rellenar el formulario
 */
public record IngresoHermano(LocalDate fechaPropuesta, boolean conMandato, boolean deBaja,
        List<ResumenCuotaExtra> cobradas, CuotaIngresoVista configuracion) {
}
