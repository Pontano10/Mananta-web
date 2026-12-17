package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Un fichero de devoluciones importado (historial, S31). */
public record ImportacionDevoluciones(UUID id, Instant creado, String formato, String nombreFichero,
        int devoluciones, int incidencias, BigDecimal importe, BigDecimal gastos) {
}
