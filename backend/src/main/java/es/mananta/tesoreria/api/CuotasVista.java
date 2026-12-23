package es.mananta.tesoreria.api;

import java.time.LocalDate;
import java.util.List;

/**
 * Configuración de cuotas de la entidad activa para un ejercicio.
 *
 * @param etiqueta          «2026» o «2026/2027» según empiece el ejercicio
 * @param ejercicioActual   el que corresponde a hoy
 * @param conRecibos        si el ejercicio ya tiene recibos ordinarios
 * @param ingreso           cuota de ingreso y duración máxima de los pagos a plazos (S50)
 */
public record CuotasVista(int ejercicio, String etiqueta, int ejercicioActual, LocalDate inicio, LocalDate fin,
        Fraccionamiento fraccionamiento, boolean prorrateoAltas, boolean conRecibos, List<ImporteCategoria> importes,
        CuotaIngresoVista ingreso) {
}
