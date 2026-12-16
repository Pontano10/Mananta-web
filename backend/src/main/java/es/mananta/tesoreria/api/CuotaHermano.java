package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * La cuota de un hermano en el ejercicio actual.
 *
 * @param fraccionamientoPropio  el que se le ha puesto a él, o {@code null} si usa el de la entidad
 * @param fraccionamientoAplicado el que se usa de verdad: si ya tiene recibos este ejercicio, el de esos recibos
 * @param deBaja                   si el hermano está de baja (S29: se le pueden anular los recibos pendientes)
 * @param bloqueado               si ya tiene recibos este ejercicio (un cambio vale desde el siguiente)
 */
public record CuotaHermano(UUID hermanoId, String categoria, int ejercicio, String etiquetaEjercicio,
        BigDecimal importeAnual, Fraccionamiento fraccionamientoEntidad, Fraccionamiento fraccionamientoPropio,
        Fraccionamiento fraccionamientoAplicado, boolean bloqueado, boolean deBaja, List<ReciboVista> recibos) {
}
