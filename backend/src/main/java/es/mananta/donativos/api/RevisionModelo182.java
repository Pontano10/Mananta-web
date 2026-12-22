package es.mananta.donativos.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Revisión previa del modelo 182 de un año (S42): los registros que llevaría el fichero (NIF enmascarado), los
 * errores que impiden generarlo y los avisos que no lo impiden, el historial de ficheros generados y un número de
 * justificante propuesto. {@code generable}: sin errores.
 */
public record RevisionModelo182(int anio, RegimenDonativos regimen, String nifDeclarante, String denominacion,
        List<Fila> declarados, BigDecimal totalDinerario, BigDecimal totalEspecie, int registros,
        List<Incidencia> errores, List<Incidencia> avisos, boolean generable, String justificantePropuesto,
        List<Generacion> historial) {

    /** Un donante con sus importes del año, porcentaje y recurrencia. */
    public record Fila(UUID donanteId, String nombre, String nif, NaturalezaDonante naturaleza, String provincia,
            BigDecimal dinerario, BigDecimal especie, BigDecimal porcentaje, boolean recurrente) {
    }

    /** Un error o aviso: código estable (para traducir) y, si es de un donante, su id y nombre. */
    public record Incidencia(String codigo, UUID donanteId, String nombre) {
    }

    /** Un fichero generado antes. */
    public record Generacion(Instant generado, String justificante, TipoDeclaracion182 tipo,
            String justificanteAnterior, int registros, BigDecimal importe) {
    }
}
