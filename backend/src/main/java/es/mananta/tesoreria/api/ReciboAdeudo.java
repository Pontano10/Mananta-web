package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.util.UUID;

/** Un recibo dentro de un adeudo. */
public record ReciboAdeudo(UUID id, String numero, String hermanoNombre, String concepto, BigDecimal importe) {
}
