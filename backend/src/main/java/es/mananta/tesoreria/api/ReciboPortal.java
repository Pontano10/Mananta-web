package es.mananta.tesoreria.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Un recibo visto desde el portal del hermano (S32): sin versión, sin notas internas ni datos bancarios.
 * {@code propio}: el recibo es de quien lo mira (no de un dependiente). {@code motivoDevolucion}: código del banco
 * si está devuelto; la pantalla lo traduce a lenguaje llano.
 */
public record ReciboPortal(UUID id, int ejercicio, String numero, UUID hermanoId, String hermanoNombre,
        boolean propio, String pagadorNombre, String concepto, String tipo, LocalDate fechaInicio, LocalDate fechaFin,
        BigDecimal importe, BigDecimal importeCobrado, BigDecimal pendiente, FormaPago formaPago, EstadoRecibo estado,
        String motivoDevolucion) {
}
