package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Vista previa de un fichero de devoluciones (S31): lo que se aplicaría y lo que no. {@code huella} se manda al
 * aplicar para comprobar que es el mismo fichero. {@code importadoEl}: si ya se importó, cuándo (entonces no se
 * aplica nada). {@code otras}: operaciones aceptadas o en curso, que no son devoluciones.
 */
public record AnalisisDevoluciones(String formato, String huella, Instant importadoEl,
        List<DevolucionPrevista> devoluciones, List<IncidenciaDevolucion> incidencias, int otras, BigDecimal total,
        BigDecimal gastosPorDefecto) {
}
