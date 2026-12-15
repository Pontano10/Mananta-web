package es.mananta.censo.api;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Mandato SEPA de un hermano (S17), esquema CORE.
 *
 * @param fechaUltimoCobro último adeudo presentado con este mandato (lo rellenan las remesas, S30)
 * @param editable         si aún se pueden corregir la referencia y la fecha (vigente y sin adeudos)
 */
public record MandatoVista(
        UUID id,
        String referencia,
        LocalDate fechaFirma,
        String tipo,
        EstadoMandato estado,
        LocalDate fechaUltimoCobro,
        LocalDate fechaCancelacion,
        MotivoCancelacionMandato motivoCancelacion,
        String observacion,
        boolean editable) {
}
