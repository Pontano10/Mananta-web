package es.mananta.tesoreria.api;

import java.math.BigDecimal;

/** Una operación del fichero que no se aplicará, con su referencia y el motivo del banco (S31). */
public record IncidenciaDevolucion(TipoIncidenciaDevolucion tipo, String referencia, String motivo,
        BigDecimal importe) {
}
